package dev.claudecraft.gametest;

import dev.claudecraft.client.ClaudeConfig;
import dev.claudecraft.client.LaptopScreen;
import dev.claudecraft.client.VoiceInput;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Hold-to-talk: the download prompt and the real download (first run only), Whisper loading inside Minecraft
 * and transcribing a spoken clip, and holding V in the world and on the laptop.
 */
public class VoiceGameTest implements FabricClientGameTest {
	private static final int TICKS_PER_MINUTE = 20 * 60;

	@Override
	public void runTest(ClientGameTestContext context) {
		try (var world = context.worldBuilder().create()) {
			context.runOnClient(mc -> ClaudeConfig.get().accessAnywhere = true);
			context.waitTicks(20);

			if (!context.computeOnClient(mc -> VoiceInput.isModelDownloaded())) {
				// First press without the model asks before downloading anything.
				context.getInput().holdKeyFor(VoiceInput.key(), 5);
				context.waitForScreen(ConfirmScreen.class);
				context.takeScreenshot("voice-download-prompt");
				context.clickScreenButton("Download");
				context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.DOWNLOADING, 100);
				context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.IDLE, 10 * TICKS_PER_MINUTE);
				check(context.computeOnClient(mc -> VoiceInput.isModelDownloaded()), "the speech model should be downloaded and pass its checksum");
			}

			// Whisper runs inside Minecraft and understands a spoken sentence.
			String text;
			try {
				text = VoiceInput.transcribeWav(VoiceGameTest.class.getResourceAsStream("/voice-test.wav"));
			} catch (Exception e) {
				throw new AssertionError("Whisper failed inside Minecraft", e);
			}
			System.out.println("[voice test] heard: " + text);
			check(text.toLowerCase().contains("oak planks"), "expected the clip to say \"oak planks\", but heard: " + text);

			// Holding V in the world starts listening. Let go on the laptop, so nothing is sent to Claude.
			context.getInput().holdKey(VoiceInput.key());
			context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.RECORDING, 40);
			context.takeScreenshot("voice-listening-world");
			context.setScreen(LaptopScreen::new);
			context.waitTicks(20);
			context.takeScreenshot("voice-listening-laptop");
			context.getInput().releaseKey(VoiceInput.key());
			context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.IDLE, TICKS_PER_MINUTE);
			System.out.println("[voice test] message box after talking in the world: \""
					+ context.computeOnClient(mc -> inputBox(mc).getValue()) + "\"");

			// On the laptop, holding V listens instead of typing a "v" into the message box.
			context.runOnClient(mc -> inputBox(mc).setValue(""));
			context.getInput().holdKey(VoiceInput.key());
			context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.RECORDING, 40);
			context.waitTicks(10);
			context.getInput().releaseKey(VoiceInput.key());
			context.waitFor(mc -> VoiceInput.state() == VoiceInput.State.IDLE, TICKS_PER_MINUTE);
			String box = context.computeOnClient(mc -> inputBox(mc).getValue());
			System.out.println("[voice test] message box after talking on the laptop: \"" + box + "\"");
			check(!box.equalsIgnoreCase("v"), "holding V on the laptop typed a v into the message box");
			context.takeScreenshot("voice-laptop-after");
			context.setScreen(() -> null);
		}
		context.setScreen(TitleScreen::new);
	}

	private static EditBox inputBox(net.minecraft.client.Minecraft mc) {
		for (var child : mc.gui.screen().children()) {
			if (child instanceof EditBox box) {
				return box;
			}
		}
		throw new AssertionError("the laptop has no message box");
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}
