//! The sample loops of AudioMixer.kt, with the same result bit for bit. Samples are left and right in turn.

/// Adds `sound`, as loud as `gain` says, to `mix`.
pub fn mix_in(mix: &mut [i32], sound: &[i16], gain: f32) {
    for (m, s) in mix.iter_mut().zip(sound) {
        *m = m.wrapping_add((f32::from(*s) * gain) as i32);
    }
}

/// One fade on the sample clock: `MixerDuckingEnvelope` and the envelope of `MixerSoftClipper`.
struct Fade {
    value: f32,
    target: f32,
    step: f32,
    remaining: f32,
}

impl Fade {
    fn load(state: &[f32]) -> Self {
        Fade { value: state[0], target: state[1], step: state[2], remaining: state[3] }
    }

    fn save(&self, state: &mut [f32]) {
        state[..4].copy_from_slice(&[self.value, self.target, self.step, self.remaining]);
    }

    fn advance(&mut self) {
        if self.remaining > 0.0 {
            self.remaining -= 1.0;
            self.value = if self.remaining == 0.0 { self.target } else { self.value + self.step };
        }
    }
}

/// The mix as 16-bit sound: the music under a spoken prompt made quieter, and peaks rounded off.
/// `state` holds the ducking fade and then the limiter fade, and moves on with the samples.
pub fn finish(mix: &[i32], music: Option<&[i32]>, state: &mut [f32]) -> Vec<i16> {
    let mut ducking = Fade::load(&state[..4]);
    let mut limiter = Fade::load(&state[4..]);
    let mut out = Vec::with_capacity(mix.len());
    for (i, &sample) in mix.iter().enumerate() {
        if i % 2 == 0 {
            if music.is_some() {
                ducking.advance();
            }
            limiter.advance();
        }
        let quieter = music.map_or(0, |music| (music[i] as f32 * ducking.value) as i32);
        out.push(soft_clip(sample.wrapping_add(quieter), limiter.value));
    }
    ducking.save(&mut state[..4]);
    limiter.save(&mut state[4..]);
    out
}

/// `MixerSoftClipper.process`
fn soft_clip(sample: i32, wet: f32) -> i16 {
    if wet == 0.0 {
        return to_i16(sample);
    }
    const KNEE: i32 = 20480;
    let rounded = |over: i32| KNEE + over * 12287 / (over + 24574);
    let clipped = match sample.clamp(-98304, 98304) {
        s if s > KNEE => rounded(s - KNEE),
        s if s < -KNEE => -rounded(-s - KNEE),
        s => s,
    };
    to_i16((sample as f32 + clipped.wrapping_sub(sample) as f32 * wet) as i32)
}

fn to_i16(sample: i32) -> i16 {
    sample.clamp(-32768, 32767) as i16
}
