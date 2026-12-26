//! Drivxfnx: the heavy sums of the app, called from `RustCore.kt`.
//!
//! Kotlin has the same sums and does them itself when a call here says "failed" or the library does not load.
//! Nothing is kept between two calls, and nothing is written to a Kotlin array before all of the work is done.

mod java;
mod picture;
mod seal;
mod sound;

use java::Java;
use jni_sys::{
    jboolean, jbyteArray, jfloat, jfloatArray, jint, jintArray, jobject, jshortArray, JNIEnv, JNI_FALSE, JNI_TRUE,
};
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

/// `RustCore.nativeMixIn`: false when it failed, and then `mix` is untouched.
///
/// # Safety
/// Only for the JVM, which passes a valid `env` and arrays of the declared types.
#[no_mangle]
pub unsafe extern "system" fn Java_com_andrerinas_openheadunit_utils_RustCore_nativeMixIn(
    env: *mut JNIEnv, _this: jobject, mix: jintArray, sound: jshortArray, gain: jfloat,
) -> jboolean {
    guarded(JNI_FALSE, || {
        let java = Java(env);
        let n = java.len(mix)?;
        let mut sum = java.ints(mix, n)?;
        sound::mix_in(&mut sum, &java.shorts(sound, n)?, gain);
        java.put_ints(mix, &sum)?;
        Some(JNI_TRUE)
    })
}

/// `RustCore.nativeFinishMix`: `music` may be null. False when it failed, and then `state` and `out` are untouched.
///
/// # Safety
/// Only for the JVM, which passes a valid `env` and arrays of the declared types.
#[no_mangle]
pub unsafe extern "system" fn Java_com_andrerinas_openheadunit_utils_RustCore_nativeFinishMix(
    env: *mut JNIEnv, _this: jobject, mix: jintArray, music: jintArray, state: jfloatArray, out: jshortArray,
) -> jboolean {
    guarded(JNI_FALSE, || {
        let java = Java(env);
        let n = java.len(mix)?;
        let mut fades = java.floats(state, 8)?;
        let music = if music.is_null() { None } else { Some(java.ints(music, n)?) };
        let finished = sound::finish(&java.ints(mix, n)?, music.as_deref(), &mut fades);
        java.put_shorts(out, &finished)?;
        java.put_floats(state, &fades)?;
        Some(JNI_TRUE)
    })
}

/// The same numbers as in RustCore.kt.
const FORGED: jint = -1;
const FAILED: jint = -2;

/// `RustCore.nativeOpen`: the length of the content now in `out`, or FORGED or FAILED with `out` untouched.
///
/// # Safety
/// Only for the JVM, which passes a valid `env` and arrays of the declared types.
#[no_mangle]
pub unsafe extern "system" fn Java_com_andrerinas_openheadunit_utils_RustCore_nativeOpen(
    env: *mut JNIEnv, _this: jobject,
    key: jbyteArray, nonce: jbyteArray, sealed: jbyteArray, sealed_length: jint, aad: jbyteArray, out: jbyteArray,
) -> jint {
    guarded(FAILED, || {
        let java = Java(env);
        let all = |array| java.bytes(array, java.len(array)?);
        let mut packet = java.bytes(sealed, usize::try_from(sealed_length).ok()?)?;
        match seal::open(&all(key)?, &all(nonce)?, &all(aad)?, &mut packet)? {
            Ok(content) => {
                java.put_bytes(out, content)?;
                jint::try_from(content.len()).ok()
            }
            Err(seal::Forged) => Some(FORGED),
        }
    })
}
