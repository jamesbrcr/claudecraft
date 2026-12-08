package dev.claudecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.claudecraft.ClaudeCraft;
import io.github.givimad.whisperjni.WhisperContext;
import io.github.givimad.whisperjni.WhisperFullParams;
import io.github.givimad.whisperjni.WhisperJNI;
import io.github.givimad.whisperjni.WhisperSamplingStrategy;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hold-to-talk: hold the voice key (V), speak, let go, and Whisper turns it into text on your computer.
 * In the world the text goes straight to Claude; with the laptop open it goes into the message box.
 * The speech model is downloaded once, after the player agrees.
 */
public final class VoiceInput {
	public enum State { IDLE, RECORDING, TRANSCRIBING, DOWNLOADING }

	/** whisper.cpp's English "base" model: a good balance of accuracy and speed. */
	static final String MODEL_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin";
	static final String MODEL_SHA256 = "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002";
	static final int MODEL_MB = 148;
	private static final Path MODEL_DIR = FabricLoader.getInstance().getGameDir().resolve("claudecraft-voice");
	private static final Path MODEL_FILE = MODEL_DIR.resolve("ggml-base.en.bin");

	private static final int SAMPLE_RATE = 16000; // What Whisper expects.
	private static final int MAX_SECONDS = 60;
	private static final int MIN_MILLIS = 300; // Shorter than this is a tap, not speech.

	private static KeyMapping key;
	private static volatile State state = State.IDLE;
	private static volatile int downloadPercent;
	private static volatile boolean stopRecording;
	private static boolean askedThisPress;
	private static boolean warnedThisPress;

	/** One thread for the model: loading it, then transcribing, in order. */
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ClaudeCraft voice");
		t.setDaemon(true);
		return t;
	});
	private static WhisperJNI whisper;
	private static WhisperContext context;

	private VoiceInput() {
	}

	static void register(KeyMapping.Category category) {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.claudecraft.voice", InputConstants.KEY_V, category));
	}

	public static KeyMapping key() {
		return key;
	}

	public static String keyName() {
		return key == null ? "V" : key.getTranslatedKeyMessage().getString();
	}

	public static State state() {
		return state;
	}

	public static boolean isModelDownloaded() {
		return Files.isRegularFile(MODEL_FILE);
	}

	/** True while the voice key is physically held. Read directly so it also works with the laptop window open. */
	public static boolean isKeyHeld() {
		if (key == null || key.isUnbound()) {
			return false;
		}
		InputConstants.Key k = KeyMappingHelper.getBoundKeyOf(key);
		if (k.getType() == InputConstants.Type.KEYBOARD) {
			return InputConstants.isKeyDown(k.getValue());
		}
		return key.isDown();
	}

	/** A short line for the laptop's title bar or the action bar, or null when there's nothing to show. */
	public static String statusLine() {
		return switch (state) {
			case RECORDING -> "● Listening… let go of " + keyName() + " to send";
			case TRANSCRIBING -> "Turning your voice into text…";
			case DOWNLOADING -> "Downloading voice model… " + downloadPercent + "%";
			case IDLE -> null;
		};
	}

	/** Called every client tick: starts recording when the key goes down and stops when it comes up. */
	static void tick(Minecraft mc) {
		boolean held = isKeyHeld();
		if (state == State.RECORDING && !held) {
			stopRecording = true;
		}
		if (!held) {
			askedThisPress = false;
			warnedThisPress = false;
		} else if (state == State.IDLE && canStartHere(mc)) {
			tryStart(mc);
		}
		String line = statusLine();
		if (line != null && mc.player != null && !(mc.gui.screen() instanceof LaptopScreen)) {
			mc.player.sendOverlayMessage(Component.literal(line)); // The laptop shows it in its title bar instead.
		}
	}

	/** In the world with no menu open, or on the laptop while its message box isn't being typed in. */
	private static boolean canStartHere(Minecraft mc) {
		Screen screen = mc.gui.screen();
		if (screen == null) {
			return mc.player != null;
		}
		return screen instanceof LaptopScreen laptop && !laptop.isTyping();
	}

	private static void tryStart(Minecraft mc) {
		if (askedThisPress || warnedThisPress) {
			return; // One message per press, not one per tick.
		}
		if (!ClaudeConfig.get().voiceInput) {
			say(mc, "Voice input is off. Turn it on with /claudecraft voice on");
			warnedThisPress = true;
			return;
		}
		if (!(mc.gui.screen() instanceof LaptopScreen) && !ClaudeCraftClient.canAccessWithoutPlacedLaptop()) {
			say(mc, "You need a laptop to talk to Claude");
			warnedThisPress = true;
			return;
		}
		if (!isModelDownloaded()) {
			askedThisPress = true;
			askToDownload(mc);
			return;
		}
		startRecording(mc);
	}

	// ----------------------------------------------------------------------------------------
	// Model download
	// ----------------------------------------------------------------------------------------

	private static void askToDownload(Minecraft mc) {
		Screen previous = mc.gui.screen();
		mc.gui.setScreen(new ConfirmScreen(yes -> {
			mc.gui.setScreen(previous);
			if (yes) {
				download();
			}
		},
				Component.literal("Set up voice input?"),
				Component.literal("Talking to Claude needs a one-time download of a speech model (about " + MODEL_MB
						+ " MB) from Hugging Face. Your voice is turned into text on this computer and never sent anywhere else."),
				Component.literal("Download"),
				Component.literal("Not now")));
	}

	/** Downloads the model in the background, checks it, then moves it into place. */
	static void download() {
		if (state != State.IDLE) {
			return;
		}
		state = State.DOWNLOADING;
		downloadPercent = 0;
		Thread t = new Thread(() -> {
			Path part = MODEL_DIR.resolve("ggml-base.en.bin.part");
			try {
				Files.createDirectories(MODEL_DIR);
				HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
				HttpResponse<InputStream> response = http.send(HttpRequest.newBuilder(URI.create(MODEL_URL)).build(),
						HttpResponse.BodyHandlers.ofInputStream());
				if (response.statusCode() != 200) {
					throw new IOException("the server answered " + response.statusCode());
				}
				long total = response.headers().firstValueAsLong("content-length").orElse(MODEL_MB * 1_000_000L);
				MessageDigest sha = MessageDigest.getInstance("SHA-256");
				try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(part)) {
					byte[] buf = new byte[1 << 16];
					long done = 0;
					for (int n; (n = in.read(buf)) > 0; ) {
						out.write(buf, 0, n);
						sha.update(buf, 0, n);
						done += n;
						downloadPercent = (int) Math.min(99, done * 100 / Math.max(1, total));
					}
				}
				if (!HexFormat.of().formatHex(sha.digest()).equals(MODEL_SHA256)) {
					throw new IOException("the file didn't match what was expected");
				}
				Files.move(part, MODEL_FILE, StandardCopyOption.REPLACE_EXISTING);
				state = State.IDLE;
				Minecraft.getInstance().execute(() -> say(Minecraft.getInstance(),
						"Voice input is ready. Hold " + keyName() + " and talk."));
			} catch (Exception e) {
				ClaudeCraft.LOGGER.warn("Voice model download failed", e);
				try {
					Files.deleteIfExists(part);
				} catch (IOException ignored) {
				}
				state = State.IDLE;
				Minecraft.getInstance().execute(() -> say(Minecraft.getInstance(),
						"Voice download failed (" + e.getMessage() + "). Hold " + keyName() + " to try again."));
			}
		}, "ClaudeCraft voice download");
		t.setDaemon(true);
		t.start();
	}

	/** Deletes the downloaded model to free disk space. */
	static boolean removeModel() throws IOException {
		if (state != State.IDLE) {
			return false;
		}
		WORKER.submit(VoiceInput::freeModel);
		return Files.deleteIfExists(MODEL_FILE);
	}

	// ----------------------------------------------------------------------------------------
	// Recording
	// ----------------------------------------------------------------------------------------

	private static void startRecording(Minecraft mc) {
		TargetDataLine line;
		AudioFormat format;
		try {
			Object[] opened = openMicrophone();
			line = (TargetDataLine) opened[0];
			format = (AudioFormat) opened[1];
		} catch (Exception e) {
			ClaudeCraft.LOGGER.warn("Could not open the microphone", e);
			say(mc, "No microphone found. Check that one is plugged in and Minecraft is allowed to use it.");
			warnedThisPress = true;
			return;
		}
		state = State.RECORDING;
		stopRecording = false;
		WORKER.submit(VoiceInput::loadModel); // Load while you talk, so it's ready when you let go.
		Thread t = new Thread(() -> record(line, format), "ClaudeCraft microphone");
		t.setDaemon(true);
		t.start();
	}

	/** Tries 16 kHz mono first (no conversion needed), then common rates the mic is more likely to offer. */
	private static Object[] openMicrophone() throws Exception {
		Exception last = null;
		for (int channels : new int[] {1, 2}) {
			for (float rate : new float[] {SAMPLE_RATE, 48000, 44100}) {
				AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
				DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
				if (!AudioSystem.isLineSupported(info)) {
					continue;
				}
				try {
					TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info);
					line.open(format);
					line.start();
					return new Object[] {line, format};
				} catch (Exception e) {
					last = e;
				}
			}
		}
		throw last != null ? last : new IOException("no supported microphone format");
	}

	private static void record(TargetDataLine line, AudioFormat format) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		long maxBytes = (long) (format.getFrameRate() * format.getFrameSize() * MAX_SECONDS);
		long started = System.currentTimeMillis();
		try {
			while (!stopRecording && bytes.size() < maxBytes) {
				int n = line.read(buf, 0, buf.length);
				if (n > 0) {
					bytes.write(buf, 0, n);
				}
			}
		} finally {
			line.stop();
			line.close();
		}
		if (System.currentTimeMillis() - started < MIN_MILLIS) {
			state = State.IDLE;
			return;
		}
		float[] samples = toWhisperSamples(bytes.toByteArray(), format);
		if (isSilence(samples)) {
			// Whisper invents words like "you" from silence, so don't ask it.
			Minecraft.getInstance().execute(() -> {
				state = State.IDLE;
				deliver(Minecraft.getInstance(), "", null);
			});
			return;
		}
		state = State.TRANSCRIBING;
		WORKER.submit(() -> transcribe(samples));
	}

	/** True when the loudest 50 ms of the recording is still very quiet: nobody spoke. */
	static boolean isSilence(float[] samples) {
		int window = SAMPLE_RATE / 20;
		double loudest = 0;
		for (int start = 0; start + window <= samples.length; start += window) {
			double sum = 0;
			for (int i = start; i < start + window; i++) {
				sum += samples[i] * samples[i];
			}
			loudest = Math.max(loudest, Math.sqrt(sum / window));
		}
		return loudest < 0.01; // About -40 dB: room noise, not a voice.
	}

	/** 16-bit PCM at any rate and channel count to 16 kHz mono floats, padded to at least a second (Whisper's minimum). */
	static float[] toWhisperSamples(byte[] pcm, AudioFormat format) {
		int channels = format.getChannels();
		int frames = pcm.length / (2 * channels);
		float[] mono = new float[frames];
		for (int f = 0; f < frames; f++) {
			float sum = 0;
			for (int c = 0; c < channels; c++) {
				int i = (f * channels + c) * 2;
				sum += (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8)) / 32768f;
			}
			mono[f] = sum / channels;
		}
		float rate = format.getSampleRate();
		float[] out = mono;
		if (rate != SAMPLE_RATE) {
			out = new float[(int) (mono.length * SAMPLE_RATE / rate)];
			for (int i = 0; i < out.length; i++) {
				double src = i * rate / SAMPLE_RATE;
				int a = (int) src;
				int b = Math.min(a + 1, mono.length - 1);
				double t = src - a;
				out[i] = (float) (mono[a] * (1 - t) + mono[b] * t);
			}
		}
		int minimum = SAMPLE_RATE + SAMPLE_RATE / 10;
		if (out.length < minimum) {
			out = java.util.Arrays.copyOf(out, minimum);
		}
		return out;
	}

	// ----------------------------------------------------------------------------------------
	// Whisper (only ever on the WORKER thread)
	// ----------------------------------------------------------------------------------------

	private static void loadModel() {
		if (context != null) {
			return;
		}
		try {
			if (whisper == null) {
				WhisperJNI.loadLibrary();
				whisper = new WhisperJNI();
			}
			context = whisper.init(MODEL_FILE);
		} catch (Throwable e) {
			ClaudeCraft.LOGGER.warn("Could not load Whisper", e);
		}
	}

	private static void freeModel() {
		if (context != null) {
			whisper.free(context);
			context = null;
		}
	}

	private static void transcribe(float[] samples) {
		String text = "";
		String problem = null;
		try {
			loadModel();
			if (context == null) {
				problem = "Voice input couldn't start on this computer. See the game log for details.";
			} else {
				text = runWhisper(samples);
				if (text == null) {
					problem = "Couldn't turn that into text. Try again.";
				}
			}
		} catch (Throwable e) {
			ClaudeCraft.LOGGER.warn("Voice transcription failed", e);
			problem = "Couldn't turn that into text. Try again.";
		}
		String finalText = text == null ? "" : text;
		String finalProblem = problem;
		Minecraft.getInstance().execute(() -> {
			state = State.IDLE;
			deliver(Minecraft.getInstance(), finalText, finalProblem);
		});
	}

	/** Whisper on 16 kHz mono samples. Returns the cleaned-up text, or null if Whisper failed. */
	private static String runWhisper(float[] samples) {
		WhisperFullParams params = new WhisperFullParams(WhisperSamplingStrategy.GREEDY);
		params.language = "en";
		params.noTimestamps = true;
		params.printProgress = false;
		params.printRealtime = false;
		params.suppressBlank = true;
		params.nThreads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
		// Helps with game words like "redstone" without changing what was said.
		params.initialPrompt = "A Minecraft player talking to Claude.";
		if (whisper.full(context, params, samples, samples.length) != 0) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < whisper.fullNSegments(context); i++) {
			sb.append(whisper.fullGetSegmentText(context, i));
		}
		return cleanUp(sb.toString());
	}

	/** Transcribes a WAV file and returns the text, waiting for the result. Used by the game test. */
	public static String transcribeWav(InputStream wav) throws Exception {
		javax.sound.sampled.AudioInputStream audio = AudioSystem.getAudioInputStream(new java.io.BufferedInputStream(wav));
		float[] samples = toWhisperSamples(audio.readAllBytes(), audio.getFormat());
		return WORKER.submit(() -> {
			loadModel();
			if (context == null) {
				throw new IOException("Whisper didn't load; see the log");
			}
			return runWhisper(samples);
		}).get();
	}

	/** Drops Whisper's markers for silence or noise, like "[BLANK_AUDIO]" or "(wind blowing)". */
	static String cleanUp(String raw) {
		String text = raw.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)|\\*[^*]*\\*", " ").replaceAll("\\s+", " ").strip();
		if (text.matches("[\\p{Punct}\\s]*") || text.matches("(?i)you[.!]?")) {
			return ""; // Nothing, or Whisper's most common word for silence.
		}
		return text;
	}

	private static void deliver(Minecraft mc, String text, String problem) {
		if (problem != null) {
			say(mc, problem);
			return;
		}
		if (text.isEmpty()) {
			say(mc, "Didn't catch that. Hold " + keyName() + " and try again.");
			return;
		}
		if (mc.gui.screen() instanceof LaptopScreen laptop) {
			laptop.insertVoiceText(text); // You can check it and press Enter.
			return;
		}
		ClaudeCraftClient.sendFromPlayer(text);
		say(mc, "Sent to Claude: " + Notifier.oneLine(text, 50));
	}

	private static void say(Minecraft mc, String message) {
		if (mc.gui.screen() instanceof LaptopScreen laptop) {
			laptop.showVoiceNote(message); // The action bar is hidden behind the laptop window.
		} else if (mc.player != null) {
			mc.player.sendOverlayMessage(Component.literal(message));
		}
	}

	static void shutdown() {
		stopRecording = true;
		WORKER.submit(VoiceInput::freeModel);
		WORKER.shutdown();
	}
}
