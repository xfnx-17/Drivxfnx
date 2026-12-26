//! Opens CarPlay's sealed packets: `CarPlayCrypto.ChaChaOpener`. The cipher itself is the RustCrypto library's.

use chacha20poly1305::{aead::AeadInOut, ChaCha20Poly1305, KeyInit, Nonce, Tag};

const TAG_SIZE: usize = 16;

/// The packet was changed on the way or belongs to another key.
pub struct Forged;

/// Opens `sealed` (the content, then its tag) where it lies and returns the content. None: a length is wrong.
pub fn open<'a>(key: &[u8], nonce: &[u8], aad: &[u8], sealed: &'a mut [u8]) -> Option<Result<&'a [u8], Forged>> {
    let cipher = ChaCha20Poly1305::new_from_slice(key).ok()?;
    let nonce = Nonce::try_from(nonce).ok()?;
    let (content, tag) = sealed.split_at_mut(sealed.len().checked_sub(TAG_SIZE)?);
    let tag = Tag::try_from(&*tag).ok()?;
    // Checks the tag first: nothing is decrypted from a forged packet.
    Some(match cipher.decrypt_inout_detached(&nonce, aad, (&mut *content).into(), &tag) {
        Ok(()) => Ok(content),
        Err(_) => Err(Forged),
    })
}
