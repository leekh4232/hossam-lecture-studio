//! Qwen's own weights (safetensors) as the files the voice engine reads (GGUF,
//! Q8_0), what the engine's `convert.py` and then its `quantize` make of them.
//! A piece of a tensor is in memory at a time, not the gigabytes of a file.

use std::collections::BTreeMap;
use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;

use serde::Deserialize;
use serde_json::Value;

extern "C" {
    fn ggml_quantize_chunk(
        kind: i32,
        src: *const f32,
        dst: *mut u8,
        start: i64,
        rows: i64,
        per_row: i64,
        imatrix: *const f32,
    ) -> usize;
    fn ggml_fp32_to_fp16_row(src: *const f32, dst: *mut u8, count: i64);
}

/// Numbers read at a time; whole blocks of Q8_0.
const PIECE: usize = 1 << 18;
/// The numbers of a block of Q8_0, and its bytes: a scale as F16, then a byte for each.
const BLOCK: (u64, u64) = (32, 34);
/// Where a tensor starts in a GGUF is a multiple of this.
const ALIGNED: u64 = 32;

/// How many bytes of the new file are written; false stops it.
pub type Tell<'a> = &'a mut dyn FnMut(u64) -> bool;

#[derive(Clone, Copy, PartialEq, Debug)]
enum Kind {
    F32 = 0,
    F16 = 1,
    Q8 = 8,
}

impl Kind {
    fn bytes(self, count: u64) -> u64 {
        match self {
            Kind::F32 => count * 4,
            Kind::F16 => count * 2,
            Kind::Q8 => count / BLOCK.0 * BLOCK.1,
        }
    }

    /// What the engine's `quantize` keeps the tensor `name` as for Q8_0: whole
    /// where the engine is sensitive to it, and F16 where its rows do not
    /// divide into blocks.
    fn of(name: &str, shape: &[u64]) -> Self {
        let sensitive = ["tok_enc.vq_", "tok_dec.vq_", "spk_enc.fc.weight"];
        let snake = [".snake.", ".act1.", ".act2."];
        let whole = shape.iter().skip_while(|n| **n == 1).count() < 2
            || sensitive.iter().any(|part| name.contains(part))
            || snake.iter().any(|part| name.contains(part));
        match shape.last() {
            _ if whole => Kind::F32,
            Some(row) if row % BLOCK.0 == 0 => Kind::Q8,
            _ => Kind::F16,
        }
    }
}

// ---------- the weights ----------

#[derive(Deserialize)]
struct Entry {
    dtype: String,
    shape: Vec<u64>,
    data_offsets: [u64; 2],
}

struct Weights {
    file: BufReader<File>,
    entries: BTreeMap<String, Entry>,
    data: u64,
}

impl Weights {
    fn open(path: &Path) -> Result<Self, String> {
        let mut file = BufReader::new(File::open(path).map_err(|e| e.to_string())?);
        let mut length = [0; 8];
        file.read_exact(&mut length).map_err(|e| e.to_string())?;
        let length = u64::from_le_bytes(length);
        let mut head = Vec::new();
        (&mut file)
            .take(length)
            .read_to_end(&mut head)
            .map_err(|e| e.to_string())?;
        let mut head: BTreeMap<String, Value> =
            serde_json::from_slice(&head).map_err(|e| e.to_string())?;
        head.remove("__metadata__");
        let entries = head
            .into_iter()
            .map(|(name, entry)| Ok((name, serde_json::from_value(entry)?)))
            .collect::<Result<_, serde_json::Error>>()
            .map_err(|e| e.to_string())?;
        Ok(Self {
            file,
            entries,
            data: 8 + length,
        })
    }

    /// The numbers of `entry` from the one at `from` on, as many as `into` holds.
    fn read(&mut self, entry: &str, from: u64, into: &mut [f32]) -> Result<(), String> {
        let Entry {
            dtype,
            data_offsets,
            ..
        } = &self.entries[entry];
        let each = match dtype.as_str() {
            "F32" => 4,
            "BF16" => 2,
            other => return Err(format!("{entry}: {other}")),
        };
        let mut bytes = vec![0; into.len() * each];
        let at = self.data + data_offsets[0] + from * each as u64;
        self.file
            .seek(SeekFrom::Start(at))
            .and_then(|_| self.file.read_exact(&mut bytes))
            .map_err(|e| e.to_string())?;
        for (number, bytes) in into.iter_mut().zip(bytes.chunks_exact(each)) {
            *number = match *bytes {
                [a, b, c, d] => f32::from_le_bytes([a, b, c, d]),
                // the upper half of an F32
                [a, b] => f32::from_le_bytes([0, 0, a, b]),
                _ => unreachable!(),
            };
        }
        Ok(())
    }
}

// ---------- the new file ----------

enum From {
    Tensor(String),
    /// A codebook as it is looked up: the sums of its vectors, each divided by how many there were.
    Codebook {
        sums: String,
        usage: String,
    },
}

struct Tensor {
    name: String,
    /// The slowest dimension first, as in the weights.
    shape: Vec<u64>,
    kind: Kind,
    from: From,
}

impl Tensor {
    fn new(name: String, shape: &[u64], from: From) -> Self {
        Self {
            kind: Kind::of(&name, shape),
            name,
            shape: shape.to_vec(),
            from,
        }
    }

    fn count(&self) -> u64 {
        self.shape.iter().product()
    }
}

/// The facts and the tensors of a GGUF.
struct Gguf {
    facts: Vec<u8>,
    count: u64,
    tensors: Vec<Tensor>,
}

fn string(into: &mut Vec<u8>, text: &str) {
    into.extend((text.len() as u64).to_le_bytes());
    into.extend(text.as_bytes());
}

impl Gguf {
    fn new(kind: &str) -> Self {
        let mut new = Self {
            facts: Vec::new(),
            count: 0,
            tensors: Vec::new(),
        };
        new.string("general.architecture", kind);
        new.number("general.quantization_version", 2);
        new.string("general.file_type", "Q8_0");
        new
    }

    fn fact(&mut self, name: &str, kind: u32, value: &[u8]) {
        string(&mut self.facts, name);
        self.facts.extend(kind.to_le_bytes());
        self.facts.extend(value);
        self.count += 1;
    }

    fn number(&mut self, name: &str, value: u32) {
        self.fact(name, 4, &value.to_le_bytes());
    }

    fn string(&mut self, name: &str, value: &str) {
        let mut bytes = Vec::new();
        string(&mut bytes, value);
        self.fact(name, 8, &bytes);
    }

    fn list(&mut self, name: &str, kind: u32, count: usize, items: Vec<u8>) {
        let mut bytes = kind.to_le_bytes().to_vec();
        bytes.extend((count as u64).to_le_bytes());
        bytes.extend(items);
        self.fact(name, 9, &bytes);
    }

    fn strings<'a>(&mut self, name: &str, values: impl IntoIterator<Item = &'a str>) {
        let (mut bytes, mut count) = (Vec::new(), 0);
        for value in values {
            string(&mut bytes, value);
            count += 1;
        }
        self.list(name, 8, count, bytes);
    }

    fn numbers(&mut self, name: &str, values: &[i32]) {
        let bytes = values.iter().flat_map(|n| n.to_le_bytes()).collect();
        self.list(name, 5, values.len(), bytes);
    }

    /// The facts of `config` named in `names`: the name it has here, and there when that is another.
    fn take(&mut self, prefix: &str, config: &Value, names: &str) -> Result<(), String> {
        for name in names.split_whitespace() {
            let (here, there) = name.split_once('=').unwrap_or((name, name));
            let here = format!("{prefix}{here}");
            let value = &config[there];
            let missing = || format!("모델의 설정에 {there}이(가) 없습니다");
            match value {
                Value::String(text) => self.string(&here, text),
                Value::Bool(on) => self.fact(&here, 7, &[u8::from(*on)]),
                Value::Array(_) => self.numbers(&here, &numbers(value).ok_or_else(missing)?),
                // the numbers with a fraction, which some are written without
                Value::Number(number) if FRACTIONS.iter().any(|end| here.ends_with(end)) => {
                    let number = number.as_f64().ok_or_else(missing)? as f32;
                    self.fact(&here, 6, &number.to_le_bytes());
                }
                _ => {
                    let number = value.as_u64().and_then(|n| u32::try_from(n).ok());
                    self.number(&here, number.ok_or_else(missing)?);
                }
            }
        }
        Ok(())
    }

    fn write(&self, weights: &mut Weights, to: &Path, tell: Tell) -> Result<(), String> {
        let mut head = b"GGUF".to_vec();
        head.extend(3u32.to_le_bytes());
        head.extend((self.tensors.len() as u64).to_le_bytes());
        head.extend(self.count.to_le_bytes());
        head.extend(&self.facts);
        let mut at = 0u64;
        for tensor in &self.tensors {
            string(&mut head, &tensor.name);
            head.extend((tensor.shape.len() as u32).to_le_bytes());
            for n in tensor.shape.iter().rev() {
                head.extend(n.to_le_bytes());
            }
            head.extend((tensor.kind as u32).to_le_bytes());
            head.extend(at.to_le_bytes());
            at += tensor.kind.bytes(tensor.count());
            at = at.next_multiple_of(ALIGNED);
        }
        let mut out = Out {
            file: BufWriter::new(File::create(to).map_err(|e| e.to_string())?),
            at: 0,
            tell,
        };
        out.put(&head)?;
        out.align()?;
        for tensor in &self.tensors {
            match &tensor.from {
                From::Codebook { sums, usage } => {
                    out.put(&packed(&codebook(weights, sums, usage)?, tensor.kind))?;
                }
                From::Tensor(entry) => {
                    let (count, mut from) = (tensor.count(), 0);
                    while from < count {
                        let mut piece = vec![0.0; PIECE.min((count - from) as usize)];
                        weights.read(entry, from, &mut piece)?;
                        out.put(&packed(&piece, tensor.kind))?;
                        from += piece.len() as u64;
                    }
                }
            }
            out.align()?;
        }
        let file = out.file.into_inner().map_err(|e| e.to_string())?;
        file.sync_all().map_err(|e| e.to_string())
    }
}

/// The ends of the names of the facts that are F32.
const FRACTIONS: [&str; 8] = [
    "eps",
    "epsilon",
    "scale",
    "rope_theta",
    "freq_base",
    "top_p",
    "penalty",
    "temperature",
];

struct Out<'a> {
    file: BufWriter<File>,
    at: u64,
    tell: Tell<'a>,
}

impl Out<'_> {
    fn put(&mut self, bytes: &[u8]) -> Result<(), String> {
        self.file.write_all(bytes).map_err(|e| e.to_string())?;
        self.at += bytes.len() as u64;
        if (self.tell)(self.at) {
            Ok(())
        } else {
            Err(io::ErrorKind::Interrupted.to_string())
        }
    }

    fn align(&mut self) -> Result<(), String> {
        let over = self.at.next_multiple_of(ALIGNED) - self.at;
        self.put(&vec![0; over as usize])
    }
}

fn codebook(weights: &mut Weights, sums: &str, usage: &str) -> Result<Vec<f32>, String> {
    let count = |weights: &Weights, entry: &str| -> usize {
        weights.entries[entry].shape.iter().product::<u64>() as usize
    };
    let mut all = vec![0.0; count(weights, sums)];
    let mut uses = vec![0.0; count(weights, usage)];
    weights.read(sums, 0, &mut all)?;
    weights.read(usage, 0, &mut uses)?;
    let length = all.len() / uses.len();
    for (vector, uses) in all.chunks_exact_mut(length).zip(&uses) {
        // the least the model itself divides by
        vector.iter_mut().for_each(|n| *n /= uses.max(1e-5));
    }
    Ok(all)
}

fn packed(numbers: &[f32], kind: Kind) -> Vec<u8> {
    let count = numbers.len() as i64;
    let mut bytes = vec![0; kind.bytes(numbers.len() as u64) as usize];
    // SAFETY: `bytes` holds what `count` numbers of `kind` take, and Q8_0 comes in whole blocks
    unsafe {
        match kind {
            Kind::F32 => return numbers.iter().flat_map(|n| n.to_le_bytes()).collect(),
            Kind::F16 => ggml_fp32_to_fp16_row(numbers.as_ptr(), bytes.as_mut_ptr(), count),
            Kind::Q8 => {
                let (from, to) = (numbers.as_ptr(), bytes.as_mut_ptr());
                ggml_quantize_chunk(kind as i32, from, to, 0, 1, count, std::ptr::null());
            }
        }
    }
    bytes
}

fn numbers(value: &Value) -> Option<Vec<i32>> {
    let number = |n: &Value| n.as_i64().and_then(|n| i32::try_from(n).ok());
    value.as_array()?.iter().map(number).collect()
}

fn json(path: &Path) -> Result<Value, String> {
    let bytes = std::fs::read(path).map_err(|e| e.to_string())?;
    serde_json::from_slice(&bytes).map_err(|e| e.to_string())
}

// ---------- the talker ----------

/// The model that speaks, from the files of Qwen3-TTS in `from`, as `to`.
pub fn talker(from: &Path, to: &Path, tell: Tell) -> Result<(), String> {
    let config = json(&from.join("config.json"))?;
    let talker = &config["talker_config"];
    let mut new = Gguf::new("qwen3-tts");
    new.string("general.name", "Qwen3-TTS-12Hz-1.7B");
    new.take(
        "qwen3-tts.",
        &config,
        "tokenizer_type model_size=tts_model_size model_type=tts_model_type
         text.im_start_id=im_start_token_id text.im_end_id=im_end_token_id
         text.tts_pad_id=tts_pad_token_id text.tts_bos_id=tts_bos_token_id
         text.tts_eos_id=tts_eos_token_id",
    )?;
    new.take(
        "qwen3-tts.",
        talker,
        "num_code_groups codec.pad_id=codec_pad_id codec.bos_id=codec_bos_id
         codec.eos_id=codec_eos_token_id codec.think_id=codec_think_id
         codec.nothink_id=codec_nothink_id codec.think_bos_id=codec_think_bos_id
         codec.think_eos_id=codec_think_eos_id",
    )?;
    let backbone = "embedding_length=hidden_size feed_forward_length=intermediate_size
         block_count=num_hidden_layers attention.head_count=num_attention_heads
         attention.head_count_kv=num_key_value_heads attention.key_length=head_dim vocab_size
         context_length=max_position_embeddings rope.freq_base=rope_theta
         attention.layer_norm_rms_epsilon=rms_norm_eps";
    new.take("qwen3-tts.talker.", talker, backbone)?;
    new.take(
        "qwen3-tts.talker.",
        talker,
        "text_vocab_size text_hidden_size position_id_per_seconds",
    )?;
    new.take(
        "qwen3-tts.talker.",
        &talker["rope_scaling"],
        "rope.mrope_section=mrope_section mrope_interleaved=interleaved",
    )?;
    let predictor = &talker["code_predictor_config"];
    new.take("qwen3-tts.code_pred.", predictor, backbone)?;
    // only the model that takes a voice after another has what hears it
    if config["speaker_encoder_config"].is_object() {
        new.take(
            "qwen3-tts.spk_enc.",
            &config["speaker_encoder_config"],
            "embedding_length=enc_dim sample_rate",
        )?;
    }
    named(
        &mut new,
        "qwen3-tts.codec.language",
        &talker["codec_language_id"],
    )?;
    if let Some(voices) = talker["spk_id"].as_object().filter(|all| !all.is_empty()) {
        named(&mut new, "qwen3-tts.codec.speaker", &talker["spk_id"])?;
        let dialect = |name: &String| talker["spk_is_dialect"][name].as_str().unwrap_or("");
        new.strings(
            "qwen3-tts.codec.speaker_dialects",
            voices.keys().map(dialect),
        );
    }
    new.take(
        "generation.",
        &json(&from.join("generation_config.json"))?,
        "do_sample top_k top_p temperature repetition_penalty subtalker_do_sample=subtalker_dosample
         subtalker_top_k subtalker_top_p subtalker_temperature max_new_tokens",
    )?;
    words(&mut new, from)?;

    let mut weights = Weights::open(&from.join("model.safetensors"))?;
    for (entry, Entry { shape, .. }) in &weights.entries {
        let name = talker_name(entry).ok_or_else(|| unknown(entry))?;
        new.tensors
            .push(Tensor::new(name, shape, From::Tensor(entry.clone())));
    }
    new.write(&mut weights, to, tell)
}

fn unknown(entry: &str) -> String {
    format!("모델에 모르는 것이 있습니다: {entry}")
}

/// A map of names to ids as two lists.
fn named(new: &mut Gguf, name: &str, map: &Value) -> Result<(), String> {
    let map = map.as_object().ok_or_else(|| unknown(name))?;
    let ids = Value::Array(map.values().cloned().collect());
    new.strings(&format!("{name}_names"), map.keys().map(String::as_str));
    new.numbers(
        &format!("{name}_ids"),
        &numbers(&ids).ok_or_else(|| unknown(name))?,
    );
    Ok(())
}

/// The words of the model's tokenizer.
fn words(new: &mut Gguf, from: &Path) -> Result<(), String> {
    let mut all: BTreeMap<u64, (String, i32)> = BTreeMap::new();
    let vocabulary = json(&from.join("vocab.json"))?;
    for (word, id) in vocabulary.as_object().into_iter().flatten() {
        let id = id.as_u64().ok_or_else(|| unknown(word))?;
        all.insert(id, (word.clone(), 1));
    }
    // the special ones, which stand for themselves
    let config = json(&from.join("tokenizer_config.json"))?;
    for (id, word) in config["added_tokens_decoder"]
        .as_object()
        .into_iter()
        .flatten()
    {
        let id = id.parse().map_err(|_| unknown(id))?;
        let word = word["content"].as_str().unwrap_or_default();
        all.insert(id, (word.into(), 4));
    }
    let last = all.keys().next_back().copied().unwrap_or(0);
    for id in 0..last {
        all.entry(id)
            .or_insert_with(|| (format!("<|unused-{id}|>"), 5));
    }
    new.string("tokenizer.ggml.model", "gpt2");
    new.strings(
        "tokenizer.ggml.tokens",
        all.values().map(|(word, _)| word.as_str()),
    );
    let kinds: Vec<i32> = all.values().map(|(_, kind)| *kind).collect();
    new.numbers("tokenizer.ggml.token_type", &kinds);
    let merges = std::fs::read_to_string(from.join("merges.txt")).map_err(|e| e.to_string())?;
    new.strings(
        "tokenizer.ggml.merges",
        merges
            .lines()
            .filter(|line| !line.is_empty() && !line.starts_with('#')),
    );
    new.number("tokenizer.ggml.eos_token_id", 151643);
    Ok(())
}

/// The part of a layer of the talker or of what predicts the codes, both a Qwen3.
fn layer_name(part: &[&str]) -> Option<&'static str> {
    Some(match part {
        ["input_layernorm"] => "attn_norm",
        ["post_attention_layernorm"] => "ffn_norm",
        ["self_attn", "q_proj"] => "attn_q",
        ["self_attn", "k_proj"] => "attn_k",
        ["self_attn", "v_proj"] => "attn_v",
        ["self_attn", "o_proj"] => "attn_output",
        ["self_attn", "q_norm"] => "attn_q_norm",
        ["self_attn", "k_norm"] => "attn_k_norm",
        ["self_attn_layer_scale"] => "attn_scale",
        ["mlp", "gate_proj"] => "ffn_gate",
        ["mlp", "up_proj" | "fc1"] => "ffn_up",
        ["mlp", "down_proj" | "fc2"] => "ffn_down",
        ["mlp_layer_scale"] => "ffn_scale",
        _ => return None,
    })
}

fn talker_name(entry: &str) -> Option<String> {
    let parts: Vec<&str> = entry.split('.').collect();
    let (end, parts) = parts.split_last()?;
    Some(match parts {
        ["talker", "model", "layers", i, part @ ..] => {
            format!("talker.blk.{i}.{}.{end}", layer_name(part)?)
        }
        ["talker", "model", "codec_embedding"] => format!("talker.codec_embd.{end}"),
        ["talker", "model", "text_embedding"] => format!("talker.text_embd.{end}"),
        ["talker", "model", "norm"] => format!("talker.output_norm.{end}"),
        ["talker", "codec_head"] => format!("talker.codec_head.{end}"),
        ["talker", "text_projection", "linear_fc1"] => format!("talker.text_proj.fc1.{end}"),
        ["talker", "text_projection", "linear_fc2"] => format!("talker.text_proj.fc2.{end}"),
        ["talker", "code_predictor", "model", "layers", i, part @ ..] => {
            format!("code_pred.blk.{i}.{}.{end}", layer_name(part)?)
        }
        ["talker", "code_predictor", "model", "codec_embedding", i] => {
            format!("code_pred.codec_embd.{i}.{end}")
        }
        ["talker", "code_predictor", "model", "norm"] => format!("code_pred.output_norm.{end}"),
        ["talker", "code_predictor", "lm_head", i] => format!("code_pred.lm_head.{i}.{end}"),
        ["talker", "code_predictor", "small_to_mtp_projection"] => {
            format!("code_pred.mtp_proj.{end}")
        }
        ["speaker_encoder", "blocks", "0", "conv"] => format!("spk_enc.conv0.{end}"),
        ["speaker_encoder", "blocks", i, "res2net_block", "blocks", j, "conv"] => {
            format!("spk_enc.blk.{i}.res2net.{j}.{end}")
        }
        ["speaker_encoder", "blocks", i, "se_block", which] => {
            format!("spk_enc.blk.{i}.se.{which}.{end}")
        }
        ["speaker_encoder", "blocks", i, tdnn, "conv"] => format!("spk_enc.blk.{i}.{tdnn}.{end}"),
        ["speaker_encoder", "asp", "conv"] => format!("spk_enc.asp.conv.{end}"),
        ["speaker_encoder", "asp", "tdnn", "conv"] => format!("spk_enc.asp.tdnn.{end}"),
        ["speaker_encoder", "mfa", "conv"] => format!("spk_enc.mfa.{end}"),
        ["speaker_encoder", "fc"] => format!("spk_enc.fc.{end}"),
        _ => return None,
    })
}

// ---------- the codec ----------

/// The model between a sound and its codes, from the files of its
/// `speech_tokenizer` in `from`, as `to`.
pub fn codec(from: &Path, to: &Path, tell: Tell) -> Result<(), String> {
    let config = json(&from.join("config.json"))?;
    let (encoder, decoder) = (&config["encoder_config"], &config["decoder_config"]);
    let mut new = Gguf::new("qwen3-tts-tokenizer");
    new.string("general.name", "Qwen3-TTS-Tokenizer-12Hz");
    new.take(
        "qwen3-tts-tokenizer.",
        &config,
        "input_sample_rate output_sample_rate decode_upsample_rate encode_downsample_rate
         encoder_valid_num_quantizers",
    )?;
    let both = "hidden_size intermediate_size head_dim num_attention_heads num_key_value_heads
         num_hidden_layers num_quantizers num_semantic_quantizers rope_theta
         layer_scale_initial_scale codebook_dim codebook_size upsampling_ratios
         vector_quantization_hidden_dim=vector_quantization_hidden_dimension";
    new.take("qwen3-tts-tokenizer.decoder.", decoder, both)?;
    new.take(
        "qwen3-tts-tokenizer.decoder.",
        decoder,
        "latent_dim decoder_dim rms_norm_eps sliding_window upsample_rates",
    )?;
    new.number("qwen3-tts-tokenizer.decoder.codebook_dim_internal", 256);
    new.take("qwen3-tts-tokenizer.encoder.", encoder, both)?;
    new.take(
        "qwen3-tts-tokenizer.encoder.",
        encoder,
        "num_filters kernel_size last_kernel_size residual_kernel_size num_residual_layers
         dilation_growth_rate compress norm_eps",
    )?;
    // the encoder has more codebooks than are used
    let count = |of: &Value, name: &str| of[name].as_u64().ok_or_else(|| unknown(name));
    let acoustic = count(&config, "encoder_valid_num_quantizers")?
        - count(encoder, "num_semantic_quantizers")?;

    let mut weights = Weights::open(&from.join("model.safetensors"))?;
    for (entry, Entry { shape, .. }) in &weights.entries {
        match codec_name(entry).ok_or_else(|| unknown(entry))? {
            Named::Tensor(name) => {
                let from = From::Tensor(entry.clone());
                new.tensors.push(Tensor::new(name, shape, from));
            }
            Named::Codebook(name, i) if !name.contains("acoustic") || i < acoustic => {
                let (whole, _) = entry.rsplit_once('.').unwrap_or_default();
                let from = From::Codebook {
                    sums: entry.clone(),
                    usage: format!("{whole}.cluster_usage"),
                };
                let name = format!("{name}.{i}.codebook");
                new.tensors.push(Tensor::new(name, shape, from));
            }
            _ => {}
        }
    }
    new.write(&mut weights, to, tell)
}

enum Named {
    Tensor(String),
    /// The sums of the codebook at this place of this list.
    Codebook(String, u64),
    /// Not needed, or read with another.
    Unused,
}

fn codec_name(entry: &str) -> Option<Named> {
    let parts: Vec<&str> = entry.split('.').collect();
    let (end, parts) = parts.split_last()?;
    let codebook = |name: String, i: &str| match *end {
        "embedding_sum" | "embed_sum" => Some(Named::Codebook(name, i.parse().ok()?)),
        "cluster_usage" | "initialized" => Some(Named::Unused),
        _ => None,
    };
    Some(Named::Tensor(match parts {
        ["encoder", "encoder", "layers", i, "conv"] => format!("tok_enc.conv.{i}.{end}"),
        ["encoder", "encoder", "layers", i, "block", j, "conv"] => {
            format!("tok_enc.res.{i}.blk.{j}.{end}")
        }
        ["encoder", "encoder_transformer", "layers", i, part @ ..] => {
            scaled(format!("tok_enc.blk.{i}.{}", layer_name(part)?), end)
        }
        ["encoder", "downsample", "conv"] => format!("tok_enc.downsample.{end}"),
        ["encoder", "quantizer", side, "layers", i, "codebook" | "_codebook"] => {
            let side = side.strip_suffix("_residual_vector_quantizer")?;
            return codebook(format!("tok_enc.vq_{side}"), i);
        }
        ["encoder", "quantizer", side, proj] => {
            let side = side.strip_suffix("_residual_vector_quantizer")?;
            format!("tok_enc.vq_{side}.{proj}.{end}")
        }
        ["decoder", "pre_conv", "conv"] => format!("tok_dec.pre_conv.{end}"),
        ["decoder", "pre_transformer", "layers", i, part @ ..] => scaled(
            format!("tok_dec.pre_tfm.blk.{i}.{}", layer_name(part)?),
            end,
        ),
        ["decoder", "pre_transformer", part] => format!("tok_dec.pre_tfm.{part}.{end}"),
        ["decoder", "upsample", i, "0", "conv"] => format!("tok_dec.upsample.{i}.conv.{end}"),
        ["decoder", "upsample", i, "1", "dwconv", "conv"] => {
            format!("tok_dec.upsample.{i}.dwconv.{end}")
        }
        ["decoder", "upsample", i, "1"] => format!("tok_dec.upsample.{i}.{end}"),
        ["decoder", "upsample", i, "1", part] => format!("tok_dec.upsample.{i}.{part}.{end}"),
        ["decoder", "decoder", i, "conv"] => format!("tok_dec.dec.{i}.conv.{end}"),
        ["decoder", "decoder", i] => format!("tok_dec.dec.{i}.snake.{end}"),
        ["decoder", "decoder", i, "block", "0"] => format!("tok_dec.dec.{i}.snake.{end}"),
        ["decoder", "decoder", i, "block", "1", "conv"] => format!("tok_dec.dec.{i}.conv_t.{end}"),
        ["decoder", "decoder", i, "block", j, part, ..] => {
            let j = j.parse::<u32>().ok()?.checked_sub(2)?;
            format!("tok_dec.dec.{i}.res.{j}.{part}.{end}")
        }
        ["decoder", "quantizer", _, "input_proj"] => return Some(Named::Unused),
        ["decoder", "quantizer", side, "output_proj"] => {
            format!("tok_dec.{}.output_proj.{end}", side.strip_prefix('r')?)
        }
        ["decoder", "quantizer", side, "vq", "layers", i, "_codebook"] => {
            return codebook(format!("tok_dec.{}", side.strip_prefix('r')?), i);
        }
        _ => return None,
    }))
}

/// A layer's scale is a tensor of its own, not the weight of one.
fn scaled(name: String, end: &str) -> String {
    if end == "scale" {
        name
    } else {
        format!("{name}.{end}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numbers_are_kept_as_the_engine_keeps_them() {
        assert_eq!(
            Kind::of("talker.blk.0.attn_q.weight", &[2048, 2048]),
            Kind::Q8
        );
        assert_eq!(
            Kind::of("talker.blk.0.attn_norm.weight", &[2048]),
            Kind::F32
        );
        assert_eq!(
            Kind::of("tok_dec.dec.0.conv.weight", &[1536, 1024, 7]),
            Kind::F16
        );
        assert_eq!(
            Kind::of("tok_dec.dec.1.snake.alpha", &[1536, 32]),
            Kind::F32
        );
        assert_eq!(
            Kind::of("tok_enc.vq_semantic.0.codebook", &[2048, 256]),
            Kind::F32
        );
        // the largest of a block is 127 of its scale
        let block: Vec<f32> = (0..32).map(|i| i as f32 * -0.5).collect();
        let bytes = packed(&block, Kind::Q8);
        assert_eq!(bytes.len(), 34);
        assert_eq!((bytes[2] as i8, bytes[33] as i8), (0, -127));
        assert_eq!(packed(&[1.0, -2.0], Kind::F16), [0x00, 0x3c, 0x00, 0xc0]);
    }

    #[test]
    fn names_are_the_engines() {
        let talker = |name: &str| talker_name(name).unwrap();
        assert_eq!(
            talker("talker.model.layers.3.mlp.down_proj.weight"),
            "talker.blk.3.ffn_down.weight"
        );
        assert_eq!(
            talker("speaker_encoder.blocks.2.res2net_block.blocks.5.conv.bias"),
            "spk_enc.blk.2.res2net.5.bias"
        );
        assert!(talker_name("talker.model.layers.3.mlp.new.weight").is_none());
        let codec = |name: &str| match codec_name(name).unwrap() {
            Named::Tensor(name) => name,
            Named::Codebook(name, i) => format!("{name}.{i}"),
            Named::Unused => "-".into(),
        };
        assert_eq!(
            codec("decoder.decoder.2.block.3.act1.alpha"),
            "tok_dec.dec.2.res.1.act1.alpha"
        );
        assert_eq!(
            codec("encoder.encoder_transformer.layers.0.mlp_layer_scale.scale"),
            "tok_enc.blk.0.ffn_scale"
        );
        assert_eq!(
            codec("decoder.quantizer.rvq_rest.vq.layers.4._codebook.embedding_sum"),
            "tok_dec.vq_rest.4"
        );
        assert_eq!(codec("decoder.quantizer.rvq_rest.input_proj.weight"), "-");
    }

    /// The files of a model in `VOICE_FROM/{own,codec}` as `VOICE_TO/*.gguf`, to hold against what the engine's scripts make.
    #[test]
    #[ignore = "needs the weights, of gigabytes"]
    fn whole_models() {
        let folder = |name: &str| std::path::PathBuf::from(std::env::var(name).unwrap());
        let (from, to) = (folder("VOICE_FROM"), folder("VOICE_TO"));
        let started = std::time::Instant::now();
        codec(&from.join("codec"), &to.join("codec.gguf"), &mut |_| true).unwrap();
        eprintln!("codec {:?}", started.elapsed());
        talker(&from.join("own"), &to.join("own.gguf"), &mut |_| true).unwrap();
        eprintln!("own {:?}", started.elapsed());
    }
}
