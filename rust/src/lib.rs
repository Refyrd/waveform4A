use std::io::ErrorKind;

use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jfloatArray, jint};
use jni::JNIEnv;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

const INITIAL_BLOCK_FRAMES: usize = 1024;
const MAX_BLOCKS: usize = 4096;

#[derive(Clone, Copy)]
struct BlockStat {
    peak: f32,
    mean_sq: f32,
}

/// Streaming peak + RMS envelope accumulator with O(MAX_BLOCKS) bounded memory.
pub struct EnvelopeAccumulator {
    channels: usize,
    block_frames: usize,
    blocks: Vec<BlockStat>,
    cur_peak: f32,
    cur_sum_sq: f32,
    cur_frames: usize,
    total_frames: u64,
}

impl EnvelopeAccumulator {
    pub fn new(channels: usize) -> Self {
        Self {
            channels: channels.max(1),
            block_frames: INITIAL_BLOCK_FRAMES,
            blocks: Vec::with_capacity(MAX_BLOCKS),
            cur_peak: 0.0,
            cur_sum_sq: 0.0,
            cur_frames: 0,
            total_frames: 0,
        }
    }

    pub fn push_interleaved(&mut self, samples: &[f32], channels: usize) {
        let ch = channels.max(1);
        self.channels = ch;
        for frame in samples.chunks_exact(ch) {
            let mut sum_abs = 0.0f32;
            let mut sum_sq = 0.0f32;
            for &s in frame {
                let a = s.abs().min(1.0);
                sum_abs += a;
                sum_sq += a * a;
            }
            let inv_ch = 1.0 / ch as f32;
            let frame_amp = sum_abs * inv_ch;
            self.cur_peak = self.cur_peak.max(frame_amp);
            self.cur_sum_sq += sum_sq * inv_ch;
            self.cur_frames += 1;
            self.total_frames += 1;

            if self.cur_frames >= self.block_frames {
                self.flush_block();
            }
        }
    }

    fn flush_block(&mut self) {
        if self.cur_frames == 0 {
            return;
        }
        self.blocks.push(BlockStat {
            peak: self.cur_peak,
            mean_sq: self.cur_sum_sq / self.cur_frames as f32,
        });
        self.cur_peak = 0.0;
        self.cur_sum_sq = 0.0;
        self.cur_frames = 0;

        if self.blocks.len() >= MAX_BLOCKS {
            self.fold_pairs();
        }
    }

    fn fold_pairs(&mut self) {
        let mut folded = Vec::with_capacity(self.blocks.len() / 2 + 1);
        for pair in self.blocks.chunks(2) {
            if pair.len() == 2 {
                folded.push(BlockStat {
                    peak: pair[0].peak.max(pair[1].peak),
                    mean_sq: (pair[0].mean_sq + pair[1].mean_sq) * 0.5,
                });
            } else {
                folded.push(pair[0]);
            }
        }
        self.blocks = folded;
        self.block_frames *= 2;
    }

    pub fn total_frames(&self) -> u64 {
        self.total_frames
    }

    pub fn finish(mut self, bar_count: usize) -> Vec<f32> {
        let count = bar_count.max(1);
        self.flush_block();
        if self.blocks.is_empty() {
            return vec![0.0; count];
        }

        let n = self.blocks.len();
        let mut bars = Vec::with_capacity(count);
        let mut max_val = 0.0f32;

        for i in 0..count {
            let start = (i * n) / count;
            let end = (((i + 1) * n) / count).max(start + 1).min(n);
            let slice = &self.blocks[start..end];

            let mut peak = 0.0f32;
            let mut sum_sq = 0.0f32;
            for b in slice {
                peak = peak.max(b.peak);
                sum_sq += b.mean_sq;
            }
            let rms = (sum_sq / slice.len() as f32).sqrt();
            let combined = 0.65 * peak + 0.35 * rms;
            max_val = max_val.max(combined);
            bars.push(combined);
        }

        if max_val > 1e-6 {
            for b in &mut bars {
                *b = (*b / max_val).powf(0.82).clamp(0.0, 1.0);
            }
        } else {
            bars.fill(0.0);
        }
        bars
    }
}

pub struct ParsedWaveform {
    pub duration_ms: u64,
    pub sample_rate: u32,
    pub channels: u32,
    pub bars: Vec<f32>,
}

/// Decodes any Symphonia-supported stream into a normalized waveform envelope.
pub fn parse_media_source(
    source: Box<dyn MediaSource>,
    ext_hint: Option<&str>,
    bar_count: usize,
) -> Result<ParsedWaveform, String> {
    let mss = MediaSourceStream::new(source, Default::default());
    let mut hint = Hint::new();
    if let Some(ext) = ext_hint.filter(|s| !s.is_empty()) {
        hint.with_extension(ext);
    }

    let probed = symphonia::default::get_probe()
        .format(
            &hint,
            mss,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(|e| format!("Unsupported or unreadable audio format: {e}"))?;

    let mut format = probed.format;
    let track = format
        .tracks()
        .iter()
        .find(|t| t.codec_params.codec != CODEC_TYPE_NULL)
        .ok_or_else(|| "No supported audio track found".to_string())?;

    let track_id = track.id;
    let mut sample_rate = track.codec_params.sample_rate.unwrap_or(44_100);
    let mut channels = track
        .codec_params
        .channels
        .map(|c| c.count() as u32)
        .unwrap_or(2);
    let mut decoder = symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
        .map_err(|e| format!("Failed to initialize decoder: {e}"))?;

    let mut acc = EnvelopeAccumulator::new(channels as usize);
    let mut sample_buf: Option<SampleBuffer<f32>> = None;
    let mut last_spec = None;

    loop {
        let packet = match format.next_packet() {
            Ok(packet) => packet,
            Err(SymphoniaError::IoError(err)) if err.kind() == ErrorKind::UnexpectedEof => break,
            Err(SymphoniaError::ResetRequired) => {
                decoder.reset();
                sample_buf = None;
                last_spec = None;
                continue;
            }
            Err(SymphoniaError::IoError(_)) => break,
            Err(e) => return Err(format!("Demux error: {e}")),
        };

        if packet.track_id() != track_id {
            continue;
        }

        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(SymphoniaError::DecodeError(_)) => continue,
            Err(SymphoniaError::ResetRequired) => {
                decoder.reset();
                sample_buf = None;
                last_spec = None;
                continue;
            }
            Err(e) => return Err(format!("Decode error: {e}")),
        };

        let spec = *decoded.spec();
        sample_rate = spec.rate;
        channels = spec.channels.count() as u32;

        let needs_new_buf = match &sample_buf {
            None => true,
            Some(buf) => last_spec != Some(spec) || buf.capacity() < decoded.capacity() * channels as usize,
        };
        if needs_new_buf {
            sample_buf = Some(SampleBuffer::<f32>::new(decoded.capacity() as u64, spec));
            last_spec = Some(spec);
        }

        let buf = sample_buf.as_mut().expect("sample buffer initialized");
        buf.copy_interleaved_ref(decoded);
        acc.push_interleaved(buf.samples(), channels as usize);
    }

    let total_frames = acc.total_frames();
    let duration_ms = if sample_rate > 0 {
        (total_frames * 1000) / sample_rate as u64
    } else {
        0
    };

    Ok(ParsedWaveform {
        duration_ms,
        sample_rate,
        channels,
        bars: acc.finish(bar_count),
    })
}

fn throw_illegal_arg(env: &mut JNIEnv, msg: &str) -> jfloatArray {
    let _ = env.throw_new("java/lang/IllegalArgumentException", msg);
    JFloatArray::default().into_raw()
}

#[no_mangle]
pub extern "system" fn Java_dev_waveform4a_audio_WaveformEngine_nativeParseFd<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    fd: jint,
    ext_hint: JString<'local>,
    bar_count: jint,
) -> jfloatArray {
    #[cfg(not(unix))]
    {
        let _ = (fd, ext_hint, bar_count);
        throw_illegal_arg(&mut env, "Raw file descriptors require Unix/Android")
    }

    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;

        if fd < 0 {
            return throw_illegal_arg(&mut env, "Invalid file descriptor");
        }
        let bars_len = (bar_count as usize).clamp(16, 4096);
        let hint = env
            .get_string(&ext_hint)
            .ok()
            .and_then(|s| s.to_str().ok().map(str::to_owned));

        // Safety: Android's ParcelFileDescriptor.detachFd() transfers sole fd ownership to Rust.
        let file = unsafe { std::fs::File::from_raw_fd(fd) };
        let parsed = match parse_media_source(Box::new(file), hint.as_deref(), bars_len) {
            Ok(p) => p,
            Err(e) => return throw_illegal_arg(&mut env, &e),
        };

        let mut packed = Vec::with_capacity(3 + parsed.bars.len());
        packed.push(parsed.duration_ms as f32);
        packed.push(parsed.sample_rate as f32);
        packed.push(parsed.channels as f32);
        packed.extend_from_slice(&parsed.bars);

        let out = match env.new_float_array(packed.len() as i32) {
            Ok(arr) => arr,
            Err(e) => return throw_illegal_arg(&mut env, &format!("JNI alloc failed: {e}")),
        };
        if let Err(e) = env.set_float_array_region(&out, 0, &packed) {
            return throw_illegal_arg(&mut env, &format!("JNI write failed: {e}"));
        }
        out.into_raw()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    fn make_pcm_wav(sample_rate: u32, samples_i16: &[i16]) -> Vec<u8> {
        let data_bytes = (samples_i16.len() * 2) as u32;
        let mut wav = Vec::with_capacity(44 + data_bytes as usize);
        wav.extend_from_slice(b"RIFF");
        wav.extend_from_slice(&(36 + data_bytes).to_le_bytes());
        wav.extend_from_slice(b"WAVEfmt ");
        wav.extend_from_slice(&16u32.to_le_bytes());
        wav.extend_from_slice(&1u16.to_le_bytes()); // PCM
        wav.extend_from_slice(&1u16.to_le_bytes()); // mono
        wav.extend_from_slice(&sample_rate.to_le_bytes());
        wav.extend_from_slice(&(sample_rate * 2).to_le_bytes());
        wav.extend_from_slice(&2u16.to_le_bytes());
        wav.extend_from_slice(&16u16.to_le_bytes());
        wav.extend_from_slice(b"data");
        wav.extend_from_slice(&data_bytes.to_le_bytes());
        for &s in samples_i16 {
            wav.extend_from_slice(&s.to_le_bytes());
        }
        wav
    }

    #[test]
    fn silence_produces_zero_bars() {
        let mut acc = EnvelopeAccumulator::new(2);
        acc.push_interleaved(&vec![0.0; 4096], 2);
        let bars = acc.finish(32);
        assert_eq!(bars.len(), 32);
        assert!(bars.iter().all(|&v| v == 0.0));
    }

    #[test]
    fn accumulator_folds_and_bounds_memory() {
        let mut acc = EnvelopeAccumulator::new(1);
        let chunk = vec![0.5f32; 8192];
        for _ in 0..600 {
            acc.push_interleaved(&chunk, 1);
        }
        assert!(acc.blocks.len() < MAX_BLOCKS);
        let bars = acc.finish(48);
        assert_eq!(bars.len(), 48);
        assert!(bars.iter().all(|&v| (v - 1.0).abs() < 1e-4));
    }

    #[test]
    fn parses_wav_envelope_end_to_end() {
        let sr = 16_000u32;
        let mut pcm = Vec::with_capacity(sr as usize);
        for i in 0..sr {
            let amp = if i < sr / 2 { 24_000.0 } else { 4_000.0 };
            let val = ((i as f32 * 0.1).sin() * amp) as i16;
            pcm.push(val);
        }
        let wav = make_pcm_wav(sr, &pcm);
        let parsed = parse_media_source(Box::new(Cursor::new(wav)), Some("wav"), 32)
            .expect("valid WAV should parse");

        assert_eq!(parsed.sample_rate, sr);
        assert_eq!(parsed.channels, 1);
        assert!((950..=1050).contains(&parsed.duration_ms));
        assert_eq!(parsed.bars.len(), 32);
        let first_half_avg: f32 = parsed.bars[..14].iter().sum::<f32>() / 14.0;
        let second_half_avg: f32 = parsed.bars[18..].iter().sum::<f32>() / 14.0;
        assert!(first_half_avg > second_half_avg * 2.0);
    }
}
