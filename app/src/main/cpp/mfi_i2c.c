// Drivxfnx: read-only access to an I2C bus for the Apple MFi chip probe.
// One I2C_RDWR transaction with a single READ message: nothing is ever written to the bus, so no
// other chip on it can be changed. Returns the bytes read, or null with the errno kept for lastError().
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <string.h>
#include <stdlib.h>
#include <sys/ioctl.h>
#include <linux/i2c.h>
#include <linux/i2c-dev.h>

// Per thread: two probes at once must not see each other's error.
static __thread int g_last_errno = 0;

#define MAX_READ 2048

JNIEXPORT jbyteArray JNICALL
Java_com_andrerinas_openheadunit_connection_carplaynative_MfiI2cNative_read(
        JNIEnv *env, jclass clazz, jstring jpath, jint address, jint count) {
    (void) clazz;
    g_last_errno = 0;
    // A whole MFi certificate (about 600-1000 bytes) comes in one read.
    if (count <= 0 || count > MAX_READ) { g_last_errno = EINVAL; return NULL; }
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (path == NULL) { g_last_errno = ENOMEM; return NULL; }
    int fd = open(path, O_RDWR | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (fd < 0) { g_last_errno = errno; return NULL; }

    unsigned char *buf = (unsigned char *) calloc((size_t) count, 1);
    if (buf == NULL) { close(fd); g_last_errno = ENOMEM; return NULL; }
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
    if (rc < 0) { free(buf); g_last_errno = err; return NULL; }

    jbyteArray out = (*env)->NewByteArray(env, count);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, count, (const jbyte *) buf);
    free(buf);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_andrerinas_openheadunit_connection_carplaynative_MfiI2cNative_lastError(JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    return g_last_errno;
}

// One WRITE message to [address]. Used only by the MFi chip client, and only on the address the
// read-only probe identified as an Apple chip (the Kotlin transport refuses every other address).
JNIEXPORT jboolean JNICALL
Java_com_andrerinas_openheadunit_connection_carplaynative_MfiI2cNative_write(
        JNIEnv *env, jclass clazz, jstring jpath, jint address, jbyteArray jdata) {
    (void) clazz;
    g_last_errno = 0;
    jsize len = (*env)->GetArrayLength(env, jdata);
    if (len <= 0 || len > 160) { g_last_errno = EINVAL; return JNI_FALSE; }
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (path == NULL) { g_last_errno = ENOMEM; return JNI_FALSE; }
    int fd = open(path, O_RDWR | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (fd < 0) { g_last_errno = errno; return JNI_FALSE; }

    unsigned char buf[160];
    (*env)->GetByteArrayRegion(env, jdata, 0, len, (jbyte *) buf);
    struct i2c_msg msg;
    msg.addr = (unsigned short) address;
    msg.flags = 0;
    msg.len = (unsigned short) len;
    msg.buf = buf;
    struct i2c_rdwr_ioctl_data data;
    data.msgs = &msg;
    data.nmsgs = 1;
    int rc = ioctl(fd, I2C_RDWR, &data);
    int err = errno;
    close(fd);
    if (rc < 0) { g_last_errno = err; return JNI_FALSE; }
    return JNI_TRUE;
}
