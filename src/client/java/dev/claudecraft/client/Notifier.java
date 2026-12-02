package dev.claudecraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** Toast, sound and (local only) chat line when Claude finishes or needs you. Runs on the game thread. */
public final class Notifier {
	private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(6000L);

	private Notifier() {
	}

	public static void notify(ClaudeSession.Status status, String title, String body) {
		Minecraft mc = Minecraft.getInstance();
		boolean laptopOpen = mc.gui.screen() instanceof LaptopScreen;

		switch (status) {
			case DONE -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 0.6f));
			case NEEDS_YOU -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2f, 0.8f));
			case ERROR -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f, 0.8f));
			default -> { }
		}

		if (laptopOpen) {
			return; // You're already looking at it.
		}

		SystemToast.addOrUpdate(mc.gui.toastManager(), TOAST_ID, Component.literal(title), Component.literal(oneLine(body, 60)));

		if (ClaudeConfig.get().echoToChat && mc.player != null) {
			ChatFormatting color = switch (status) {
				case DONE -> ChatFormatting.GREEN;
				case NEEDS_YOU -> ChatFormatting.YELLOW;
				default -> ChatFormatting.RED;
			};
			Component line = Component.literal("[Claude] ").withStyle(color)
					.append(Component.literal(oneLine(body, 240)).withStyle(ChatFormatting.WHITE))
					.append(Component.literal("  (" + ClaudeCraftClient.openKeyName() + " to open)").withStyle(ChatFormatting.DARK_GRAY));
			mc.gui.hud.getChat().addClientSystemMessage(line);
		}
	}

	static String oneLine(String text, int max) {
		if (text == null) {
			return "";
		}
		String s = text.replaceAll("\\s+", " ").strip();
		return s.length() > max ? s.substring(0, max - 1) + "…" : s;
	}
}
