//! The last steps of the blurred background: `enlarge` in BackdropPixels.kt, with the same result bit for bit.

/// Red, green and blue planes of `size`, scaled to `out`, blurred twice and rounded to opaque pixels.
pub fn enlarge(planes: &[Vec<f32>; 3], size: (usize, usize), out: (usize, usize), radius: usize) -> Vec<i32> {
    let big = planes.each_ref().map(|plane| {
        let mut p = scale(plane, size, out);
        let mut turned = vec![0.0; p.len()];
        for _ in 0..2 {
            box_pass(&p, &mut turned, out.0, out.1, radius);
            box_pass(&turned, &mut p, out.1, out.0, radius);
        }
        p
    });
    dither(&big)
}

/// Where each new pixel lies in the old row: the two neighbours and how far it is from the first.
fn steps(from: usize, to: usize) -> Vec<(usize, usize, f32)> {
    (0..to)
        .map(|i| {
            let at = ((i as f32 + 0.5) * from as f32 / to as f32 - 0.5).clamp(0.0, from as f32 - 1.0);
            let first = at as usize;
            (first, (first + 1).min(from - 1), at - first as f32)
        })
        .collect()
}

fn scale(p: &[f32], (w, h): (usize, usize), (out_w, out_h): (usize, usize)) -> Vec<f32> {
    let columns = steps(w, out_w);
    let mut out = Vec::with_capacity(out_w * out_h);
    for (y0, y1, fy) in steps(h, out_h) {
        let (above, below) = (&p[y0 * w..][..w], &p[y1 * w..][..w]);
        out.extend(columns.iter().map(|&(x0, x1, fx)| {
            let a = above[x0] + (above[x1] - above[x0]) * fx;
            let b = below[x0] + (below[x1] - below[x0]) * fx;
            a + (b - a) * fy
        }));
    }
    out
}

/// One horizontal box pass, written transposed, so running it twice blurs both ways.
fn box_pass(src: &[f32], dst: &mut [f32], w: usize, h: usize, radius: usize) {
    let n = (2 * radius + 1) as f64;
    for (y, row) in src.chunks_exact(w).enumerate() {
        // The same order as in Kotlin: from the left, the edges repeated.
        let mut sum = 0.0f64;
        for _ in 0..radius {
            sum += f64::from(row[0]);
        }
        for k in 0..=radius {
            sum += f64::from(row[k.min(w - 1)]);
        }
        for x in 0..w {
            dst[x * h + y] = (sum / n) as f32;
            sum += f64::from(row[(x + radius + 1).min(w - 1)] - row[x.saturating_sub(radius)]);
        }
    }
}

/// Rounds to 8 bits with up to one level of noise, the same every time.
fn dither(planes: &[Vec<f32>; 3]) -> Vec<i32> {
    let mut seed = 0x2545_F491_u32;
    let mut noise = || {
        seed ^= seed << 13;
        seed ^= seed >> 17;
        seed ^= seed << 5;
        (seed & 0xFFFF) as f32 / 65536.0 + (seed >> 16) as f32 / 65536.0 - 1.0
    };
    (0..planes[0].len())
        .map(|i| {
            planes.iter().fold(0xFF_i32, |v, plane| (v << 8) | ((plane[i] + 0.5 + noise()) as i32).clamp(0, 255))
        })
        .collect()
}
