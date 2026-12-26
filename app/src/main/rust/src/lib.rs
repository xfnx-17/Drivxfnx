//! Drivxfnx: the heavy sums of the app, called from `RustCore.kt`.
//!
//! Kotlin has the same sums and does them itself when a call here says "failed" or the library does not load.
//! Nothing is kept between two calls, and nothing is written to a Kotlin array before all of the work is done.

mod java;
mod picture;

use java::Java;
use jni_sys::{jboolean, jfloatArray, jint, jintArray, jobject, JNIEnv, JNI_FALSE, JNI_TRUE};
use std::panic::{catch_unwind, AssertUnwindSafe};

/// Runs one call. A panic must not cross into Kotlin: it counts as failed, like `None`.
fn guarded<T>(failed: T, work: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(work)).ok().flatten().unwrap_or(failed)
}

/// `RustCore.nativeEnlarge`: false when it failed, and then `out` is untouched.
///
/// # Safety
/// Only for the JVM, which passes a valid `env` and arrays of the declared types.
#[no_mangle]
pub unsafe extern "system" fn Java_com_andrerinas_openheadunit_utils_RustCore_nativeEnlarge(
    env: *mut JNIEnv, _this: jobject,
    red: jfloatArray, green: jfloatArray, blue: jfloatArray, w: jint, h: jint,
    out: jintArray, out_w: jint, out_h: jint, radius: jint,
) -> jboolean {
    guarded(JNI_FALSE, || {
        let java = Java(env);
        let size = |w: jint, h: jint| usize::try_from(w).ok()?.checked_mul(usize::try_from(h).ok()?).filter(|n| *n > 0);
        let (small, big) = (size(w, h)?, size(out_w, out_h)?);
        let radius = usize::try_from(radius).ok()?;
        if java.len(out)? != big {
            return None;
        }
        let planes = [java.floats(red, small)?, java.floats(green, small)?, java.floats(blue, small)?];
        let picture = picture::enlarge(&planes, (w as usize, h as usize), (out_w as usize, out_h as usize), radius);
        java.put_ints(out, &picture)?;
        Some(JNI_TRUE)
    })
}
