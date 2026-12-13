// Drivxfnx: read-only access to an I2C bus for the Apple MFi chip probe.
// One I2C_RDWR transaction with a single READ message: nothing is ever written to the bus, so no
// other chip on it can be changed. Returns the bytes read, or null with the errno kept for lastError().
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <string.h>
#include <sys/ioctl.h>
#include <linux/i2c.h>
#include <linux/i2c-dev.h>

// Per thread: two probes at once must not see each other's error.
static __thread int g_last_errno = 0;

JNIEXPORT jbyteArray JNICALL
Java_com_andrerinas_openheadunit_connection_carplaynative_MfiI2cNative_read(
        JNIEnv *env, jclass clazz, jstring jpath, jint address, jint count) {
    (void) clazz;
    g_last_errno = 0;
    if (count <= 0 || count > 64) { g_last_errno = EINVAL; return NULL; }
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (path == NULL) { g_last_errno = ENOMEM; return NULL; }
    int fd = open(path, O_RDWR | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (fd < 0) { g_last_errno = errno; return NULL; }

    unsigned char buf[64];
    memset(buf, 0, sizeof(buf));
    struct i2c_msg msg;
    msg.addr = (unsigned short) address;
    msg.flags = I2C_M_RD;
    msg.len = (unsigned short) count;
    msg.buf = buf;
    struct i2c_rdwr_ioctl_data data;
    data.msgs = &msg;
    data.nmsgs = 1;
    int rc = ioctl(fd, I2C_RDWR, &data);
    int err = errno;
    close(fd);
    if (rc < 0) { g_last_errno = err; return NULL; }

    jbyteArray out = (*env)->NewByteArray(env, count);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, count, (const jbyte *) buf);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_andrerinas_openheadunit_connection_carplaynative_MfiI2cNative_lastError(JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    return g_last_errno;
}
