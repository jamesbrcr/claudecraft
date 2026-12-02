package dev.claudecraft.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Sound and toast when Claude finishes or needs you. Runs on the game thread.
 * Claude's words only appear on the laptop (the window, or the mini screen while it's in your
 * offhand), unless you turn on /claudecraft echo, which copies replies into your local chat.
 */
public final class Notifier {
	private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(6000L);

	private Notifier() {
	}

	public static void notify(ClaudeSession session, ClaudeSession.Status status, String title, String body) {
		Minecraft mc = Minecraft.getInstance();
		boolean background = session != ClaudeSession.get();
		if (background) {
			title = title + " (" + oneLine(session.title(), 24) + ")"; // Say which tab, since it isn't the one shown.
		}

		ClaudeConfig cfg = ClaudeConfig.get();
		if (cfg.sounds) switch (status) {
			case DONE -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 0.6f));
			case NEEDS_YOU -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2f, 0.8f));
			case ERROR -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f, 0.8f));
			default -> { }
		}

		if (mc.gui.screen() instanceof LaptopScreen && !background) {
			return; // You're already reading it.
		}

		// Optional (off by default): copy Claude's reply into your chat. Client side only, never sent to the server.
		if (cfg.echoRepliesToChat && mc.player != null) {
			ChatFormatting color = switch (status) {
				case DONE -> ChatFormatting.GREEN;
				case NEEDS_YOU -> ChatFormatting.YELLOW;
				default -> ChatFormatting.RED;
			};
			ClaudeSession.PermissionRequest pr = session.pendingPermission();
			String text = pr != null
					? "wants to use " + pr.summary() + ". Type yes or no (laptop in offhand), or /claudecraft allow | deny."
					: (body == null ? "" : body.strip());
			mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Claude] ").withStyle(color)
					.append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
		}

		// No toast while the mini screen in your offhand already shows it, or if toasts are turned off.
		if (!cfg.toasts || (ClaudeCraftClient.isLaptopInOffhand() && !background)) {
			return;
		}
		String key = ClaudeCraftClient.openKeyName();
		String hint = switch (status) {
			case NEEDS_YOU -> "Press " + key + " to answer";
			case ERROR -> "Press " + key + " to see what happened";
			default -> "Press " + key + " to read the reply";
		};
		SystemToast.addOrUpdate(mc.gui.toastManager(), TOAST_ID, Component.literal(title), Component.literal(hint));
	}

	static String oneLine(String text, int max) {
		if (text == null) {
			return "";
		}
		String s = text.replaceAll("\\s+", " ").strip();
		return s.length() > max ? s.substring(0, max - 1) + "…" : s;
	}
}
