package dev.claudecraft.client;

import dev.claudecraft.ClaudeCraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the small status light in the top-left corner, and the mini laptop screen beside your
 * gameplay while the laptop is held in your offhand.
 */
public final class StatusHud {
	static final int CLAUDE_ORANGE = 0xFFD97757;
	static final int GREEN = 0xFF4CC26A;
	static final int YELLOW = 0xFFF2C94C;
	static final int RED = 0xFFE5534B;
	static final int GREY = 0xFF8A8A8A;

	private StatusHud() {
	}

	public static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.gui.hud.isHidden()) {
			return;
		}
		ClaudeSession session = ClaudeSession.get();
		boolean holdingLaptop = mc.player.getOffhandItem().getItem() == ClaudeCraft.LAPTOP_ITEM;

		boolean chatOpen = mc.gui.screen() instanceof ChatScreen;
		if (holdingLaptop && (mc.gui.screen() == null || chatOpen)) {
			drawOffhandScreen(g, mc.font, session, chatOpen);
		} else {
			drawStatusLight(g, mc.font, session, 10, 10, true);
		}
	}

	/** The status light: grey idle, spinning orange working, pulsing yellow needs you, green done, red error. */
	static void drawStatusLight(GuiGraphicsExtractor g, Font font, ClaudeSession session, int cx, int cy, boolean withLabel) {
		ClaudeSession.Status status = session.status();
		long t = Util.getMillis();
		String label = null;
		int labelColor = 0xFFFFFFFF;

		switch (status) {
			case IDLE -> {
				if (!session.isRunning() && session.transcript().isEmpty()) {
					return; // Nothing to show until you start using Claude.
				}
				disc(g, cx, cy, 3, GREY);
			}
			case WORKING -> {
				int lead = (int) ((t / 90) % 8);
				for (int i = 0; i < 8; i++) {
					double a = Math.PI * 2 * i / 8 - Math.PI / 2;
					int x = cx + (int) Math.round(Math.cos(a) * 5);
					int y = cy + (int) Math.round(Math.sin(a) * 5);
					int age = (lead - i + 8) % 8; // 0 = brightest
					int alpha = Math.max(40, 255 - age * 30);
					g.fill(x - 1, y - 1, x + 1, y + 1, (alpha << 24) | (CLAUDE_ORANGE & 0xFFFFFF));
				}
			}
			case NEEDS_YOU -> {
				double pulse = 0.5 + 0.5 * Math.sin(t / 250.0);
				disc(g, cx, cy, 6, ((int) (70 + 100 * pulse) << 24) | (YELLOW & 0xFFFFFF));
				disc(g, cx, cy, 4, YELLOW);
				label = "Claude needs you";
				labelColor = YELLOW;
			}
			case DONE -> {
				disc(g, cx, cy, 5, GREEN);
				// A small check mark.
				g.fill(cx - 3, cy, cx - 1, cy + 2, 0xFFFFFFFF);
				g.fill(cx - 1, cy + 1, cx + 1, cy + 3, 0xFFFFFFFF);
				g.fill(cx + 1, cy - 1, cx + 3, cy + 1, 0xFFFFFFFF);
				g.fill(cx + 2, cy - 3, cx + 4, cy - 1, 0xFFFFFFFF);
				label = "Claude is done";
				labelColor = GREEN;
			}
			case ERROR -> {
				disc(g, cx, cy, 5, RED);
				g.fill(cx - 1, cy - 3, cx + 1, cy + 1, 0xFFFFFFFF);
				g.fill(cx - 1, cy + 2, cx + 1, cy + 4, 0xFFFFFFFF);
				label = "Claude hit a problem";
				labelColor = RED;
			}
		}
		if (withLabel && label != null) {
			g.text(font, label, cx + 10, cy - 4, labelColor, true);
		}
	}

	private static void drawOffhandScreen(GuiGraphicsExtractor g, Font font, ClaudeSession session, boolean chatOpen) {
		int w = 170;
		int h = 104;
		int x = 6;
		int y = Math.max(20, g.guiHeight() / 2 - h / 2 - 20);

		// Laptop lid with a bezel, and a thin base underneath.
		g.fill(x, y, x + w, y + h, 0xE0303236);
		g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xE8151618);
		g.fill(x - 4, y + h, x + w + 4, y + h + 3, 0xE0484B50);

		int sx = x + 6;
		int sw = w - 12;
		drawStatusLight(g, font, session, sx + 4, y + 10, false);
		g.text(font, "Claude · " + statusText(session), sx + 12, y + 6, 0xFFE8E8E8, false);
		g.fill(sx, y + 17, sx + sw, y + 18, 0x40FFFFFF);

		int lineTop = y + 21;
		int lineBottom = y + h - 6;
		int maxLines = (lineBottom - lineTop) / font.lineHeight;

		List<FormattedCharSequence> lines = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();
		ClaudeSession.PermissionRequest pr = session.pendingPermission();
		List<ClaudeSession.Entry> entries = session.transcript();
		int start = Math.max(0, entries.size() - 6);
		for (int i = start; i < entries.size(); i++) {
			ClaudeSession.Entry e = entries.get(i);
			String prefix = switch (e.kind()) {
				case USER -> "> ";
				case TOOL -> "• ";
				default -> "";
			};
			int color = switch (e.kind()) {
				case USER -> CLAUDE_ORANGE;
				case TOOL, INFO -> GREY;
				case ERROR -> RED;
				default -> 0xFFE8E8E8;
			};
			for (FormattedCharSequence seq : font.split(FormattedText.of(prefix + e.text()), sw)) {
				lines.add(seq);
				colors.add(color);
			}
		}
		if (pr != null) {
			for (FormattedCharSequence seq : font.split(FormattedText.of("Allow " + pr.summary() + "? Type yes or no in chat."), sw)) {
				lines.add(seq);
				colors.add(YELLOW);
			}
		}

		int from = Math.max(0, lines.size() - maxLines);
		int ly = lineTop;
		for (int i = from; i < lines.size(); i++) {
			g.text(font, lines.get(i), sx, ly, colors.get(i), false);
			ly += font.lineHeight;
		}
		if (lines.isEmpty()) {
			String hint = ClaudeConfig.get().offhandChatToClaude
					? "Type in chat to talk to Claude. Start with ! to chat publicly."
					: "Press " + ClaudeCraftClient.openKeyName() + " to talk to Claude";
			int hy = lineTop;
			for (FormattedCharSequence seq : font.split(FormattedText.of(hint), sw)) {
				g.text(font, seq, sx, hy, GREY, false);
				hy += font.lineHeight;
			}
		}
		if (chatOpen && ClaudeConfig.get().offhandChatToClaude) {
			g.text(font, "Chat goes to Claude · ! for public", x + 4, y + h + 6, CLAUDE_ORANGE, true);
		}
	}

	static String statusText(ClaudeSession session) {
		return switch (session.status()) {
			case IDLE -> "idle";
			case WORKING -> "working…";
			case NEEDS_YOU -> "needs you";
			case DONE -> "done";
			case ERROR -> "error";
		};
	}

	static int statusColor(ClaudeSession.Status status) {
		return switch (status) {
			case IDLE -> GREY;
			case WORKING -> CLAUDE_ORANGE;
			case NEEDS_YOU -> YELLOW;
			case DONE -> GREEN;
			case ERROR -> RED;
		};
	}

	/** A filled circle drawn as horizontal strips. */
	static void disc(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
		for (int dy = -r; dy <= r; dy++) {
			int dx = (int) Math.floor(Math.sqrt(r * r - dy * dy + 0.5));
			g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
		}
	}
}
