//! Copies between Kotlin arrays and Rust. Every length is checked first, so the JVM never has to throw.

use jni_sys::{jarray, jbyteArray, jfloatArray, jint, jintArray, jshort, jshortArray, jsize, JNIEnv};

pub struct Java(pub *mut JNIEnv);

/// Copies the first `n` items of an array.
macro_rules! reads {
    ($name:ident, $array:ty, $item:ty, $region:ident) => {
        pub fn $name(&self, from: $array, n: usize) -> Option<Vec<$item>> {
            if self.len(from)? < n {
                return None;
            }
            let mut to = vec![<$item>::default(); n];
            unsafe { ((**self.0).$region)?(self.0, from, 0, n as jsize, to.as_mut_ptr().cast()) };
            Some(to)
        }
    };
}

/// Writes all of `from` to the start of an array.
macro_rules! writes {
    ($name:ident, $array:ty, $item:ty, $region:ident) => {
        pub fn $name(&self, to: $array, from: &[$item]) -> Option<()> {
            if self.len(to)? < from.len() {
                return None;
            }
            unsafe { ((**self.0).$region)?(self.0, to, 0, from.len() as jsize, from.as_ptr().cast()) };
            Some(())
        }
    };
}

impl Java {
    /// None for null.
    pub fn len(&self, array: jarray) -> Option<usize> {
        if array.is_null() {
            return None;
        }
        usize::try_from(unsafe { ((**self.0).GetArrayLength)?(self.0, array) }).ok()
    }

    reads!(bytes, jbyteArray, u8, GetByteArrayRegion);
    reads!(floats, jfloatArray, f32, GetFloatArrayRegion);
    reads!(ints, jintArray, jint, GetIntArrayRegion);
    reads!(shorts, jshortArray, jshort, GetShortArrayRegion);
    writes!(put_bytes, jbyteArray, u8, SetByteArrayRegion);
    writes!(put_floats, jfloatArray, f32, SetFloatArrayRegion);
    writes!(put_ints, jintArray, jint, SetIntArrayRegion);
    writes!(put_shorts, jshortArray, jshort, SetShortArrayRegion);
}
