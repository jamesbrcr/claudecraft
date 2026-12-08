package dev.claudecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The laptop: a small Claude desktop-app style chat window. Only ever shown on your own screen. */
public class LaptopScreen extends Screen {
	private static final int BG_WINDOW = 0xF01E1F22;
	private static final int BG_TITLE = 0xFF2A2B2F;
	private static final int TEXT = 0xFFE8E6E3;
	private static final int TEXT_DIM = 0xFF9A9894;

	private record Line(FormattedCharSequence text, int color, int x, int bubbleColor) { }

	private static final int TAB_H = 14;
	private static final int TAB_MAX_W = 110;

	/** The tab being shown; when the selected tab changes, the conversation view is rebuilt. */
	private ClaudeSession shownTab;
	/** Short message under the tab bar, e.g. when there are too many tabs. */
	private String tabNote = "";
	private long tabNoteUntil;

	private static ClaudeSession session() {
		return ClaudeTabs.active();
	}

	private EditBox input;
	private String voiceNote = "";
	private long voiceNoteUntil;
	private Button sendButton;
	private Button allowButton;
	private Button denyButton;
	private Button stopButton;
	private Button installButton;
	private Button signInButton;
	private Button retryButton;
	/** Shown under the setup steps, e.g. when no terminal could be opened. */
	private String setupNote = "";

	private int left;
	private int top;
	private int right;
	private int bottom;
	private int chatTop;
	private int chatBottom;

	private final List<Line> lines = new ArrayList<>();
	private int builtRevision = -1;
	private int builtWidth = -1;
	private int scrollFromBottom;

	public LaptopScreen() {
		super(Component.literal("Claude"));
	}

	@Override
	protected void init() {
		int w = Math.min(width - 20, 460);
		int h = height - 20;
		left = (width - w) / 2;
		right = left + w;
		top = 10;
		bottom = top + h;

		addRenderableWidget(Button.builder(Component.literal("New"), b -> {
			if (!ClaudeTabs.newTab()) {
				showTabNote("You can have up to " + ClaudeTabs.MAX_TABS + " tabs. Close one with its × first.");
			}
		}).bounds(right - 92, top + 3, 42, 14).build());
		stopButton = addRenderableWidget(Button.builder(Component.literal("Stop"), b -> session().interrupt())
				.bounds(right - 46, top + 3, 42, 14).build());

		String previous = input == null ? "" : input.getValue();
		input = new EditBox(font, left + 6, bottom - 22, w - 62, 18, Component.literal("Message Claude"));
		input.setMaxLength(8000);
		input.setHint(Component.literal("Type, or hold " + VoiceInput.keyName() + " to talk · "
				+ ClaudeCraftClient.openKeyName() + " or Esc to close"));
		input.setValue(previous);
		addRenderableWidget(input);
		sendButton = addRenderableWidget(Button.builder(Component.literal("Send"), b -> submit())
				.bounds(right - 52, bottom - 22, 46, 18).build());

		allowButton = addRenderableWidget(Button.builder(Component.literal("Allow"), b -> session().answerPermission(true))
				.bounds(right - 104, bottom - 46, 48, 18).build());
		denyButton = addRenderableWidget(Button.builder(Component.literal("Deny"), b -> session().answerPermission(false))
				.bounds(right - 52, bottom - 46, 46, 18).build());

		// Setup buttons, shown in the middle of the window until Claude Code is installed and signed in.
		int mid = (left + right) / 2;
		int buttonY = setupButtonY();
		installButton = addRenderableWidget(Button.builder(Component.literal("Install Claude Code"),
						b -> net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(ClaudeSession.INSTALL_URL)))
				.bounds(mid - 124, buttonY, 120, 20).build());
		signInButton = addRenderableWidget(Button.builder(Component.literal("Sign in"), b -> {
			setupNote = ClaudeSession.openSignInTerminal()
					? "A terminal opened. Finish signing in there, then press Try again."
					: "Couldn't open a terminal. Open one yourself and run: claude auth login";
		}).bounds(mid - 124, buttonY, 120, 20).build());
		retryButton = addRenderableWidget(Button.builder(Component.literal("Try again"), b -> {
			setupNote = "";
			ClaudeSession.checkSetup(null);
		}).bounds(mid + 4, buttonY, 120, 20).build());

		// The message box starts unselected so the open/close key can close the laptop.
		// Typing any other character selects it automatically (see charTyped).
		builtWidth = -1;
		session().acknowledge();
		if (ClaudeSession.setup() != ClaudeSession.Setup.READY) {
			ClaudeSession.checkSetup(null);
		}
		// Set the buttons' state now, so Allow/Deny/Stop don't flash as usable until the first tick.
		updateButtons();
	}

	private void updateButtons() {
		boolean asking = session().pendingPermission() != null;
		allowButton.visible = asking;
		denyButton.visible = asking;
		ClaudeSession.Status s = session().status();
		stopButton.active = s == ClaudeSession.Status.WORKING || s == ClaudeSession.Status.NEEDS_YOU;

		ClaudeSession.Setup setup = ClaudeSession.setup();
		boolean ready = setup == ClaudeSession.Setup.READY;
		installButton.visible = setup == ClaudeSession.Setup.NOT_INSTALLED;
		signInButton.visible = setup == ClaudeSession.Setup.NOT_LOGGED_IN;
		retryButton.visible = setup == ClaudeSession.Setup.NOT_INSTALLED || setup == ClaudeSession.Setup.NOT_LOGGED_IN;
		retryButton.active = !ClaudeSession.isCheckingSetup();
		input.active = ready;
		input.setEditable(ready);
		sendButton.active = ready;
	}

	private int setupButtonY() {
		return (top + 24 + TAB_H + bottom - 28) / 2 + 24;
	}

	/** Steps shown in place of the conversation until Claude Code is installed and signed in. */
	private void drawSetup(GuiGraphicsExtractor g) {
		ClaudeSession.Setup setup = ClaudeSession.setup();
		int mid = (left + right) / 2;
		int textWidth = right - left - 40;
		List<String> lines = new ArrayList<>();
		String title;
		if (setup == ClaudeSession.Setup.UNKNOWN) {
			g.centeredText(font, "Checking Claude Code…", mid, setupButtonY() - 20, TEXT_DIM);
			return;
		} else if (setup == ClaudeSession.Setup.NOT_INSTALLED) {
			title = "Set up Claude Code";
			lines.add("The laptop talks to Claude Code on this computer, using your own Claude plan (like Pro or Max).");
			lines.add("1. Press Install Claude Code and follow the steps for your computer.");
			lines.add("2. Come back here and press Try again.");
		} else {
			title = "Sign in to Claude Code";
			lines.add("Claude Code is installed but not signed in yet.");
			lines.add("1. Press Sign in. A terminal opens and your browser asks you to log in.");
			lines.add("2. When it says you're signed in, come back here and press Try again.");
		}
		List<FormattedCharSequence> wrapped = new ArrayList<>();
		for (String l : lines) {
			wrapped.addAll(font.split(FormattedText.of(l), textWidth));
		}
		int y = setupButtonY() - 12 - wrapped.size() * (font.lineHeight + 1) - 16;
		g.centeredText(font, title, mid, y, StatusHud.CLAUDE_ORANGE);
		y += 16;
		for (FormattedCharSequence seq : wrapped) {
			g.text(font, seq, mid - font.width(seq) / 2, y, TEXT, false);
			y += font.lineHeight + 1;
		}
		String note = ClaudeSession.isCheckingSetup() ? "Checking…" : setupNote;
		if (!note.isEmpty()) {
			for (FormattedCharSequence seq : font.split(FormattedText.of(note), textWidth)) {
				g.text(font, seq, mid - font.width(seq) / 2, setupButtonY() + 28, TEXT_DIM, false);
			}
		}
	}

	private void submit() {
		String text = input.getValue();
		if (!text.isBlank()) {
			session().send(text);
			input.setValue("");
			scrollFromBottom = 0;
			// Deselect the box so the open/close key works again; typing reselects it.
			setFocused(null);
			input.setFocused(false);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
		if (input.isFocused()) {
			if (enter) {
				submit();
				return true;
			}
			return super.keyPressed(event); // Typing: the open/close key just types its letter.
		}
		if (ClaudeCraftClient.openKey() != null && ClaudeCraftClient.openKey().matches(event)) {
			onClose();
			return true;
		}
		if (enter) {
			if (!input.getValue().isBlank()) {
				submit(); // Something is waiting in the box (e.g. spoken text): send it.
			} else {
				setFocused(input);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	/** True while the message box is selected, so keys type letters instead of acting as shortcuts. */
	public boolean isTyping() {
		return input != null && input.isFocused();
	}

	/**
	 * Puts spoken text into the message box, ready to check and send with Enter. The box stays unselected,
	 * so holding the talk key again adds more instead of typing its letter.
	 */
	public void insertVoiceText(String text) {
		if (input == null || !input.active) {
			showVoiceNote("Finish setting up Claude Code first.");
			return;
		}
		String current = input.getValue();
		input.setValue(current.isBlank() ? text : current.stripTrailing() + " " + text);
		input.moveCursorToEnd(false);
		showVoiceNote("Press Enter to send, or hold " + VoiceInput.keyName() + " to add more");
	}

	public void showVoiceNote(String note) {
		voiceNote = note;
		voiceNoteUntil = System.currentTimeMillis() + 4000;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (!input.isFocused() && VoiceInput.isKeyHeld()) {
			return true; // That's the talk key, not typing.
		}
		if (!input.isFocused() && event.isAllowedChatCharacter()) {
			setFocused(input);
			return input.charTyped(event);
		}
		return super.charTyped(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int visible = (chatBottom - chatTop) / font.lineHeight;
		int max = Math.max(0, lines.size() - visible);
		scrollFromBottom = Math.max(0, Math.min(max, scrollFromBottom + (int) Math.signum(scrollY) * 3));
		return true;
	}

	@Override
	public void tick() {
		updateButtons();
		ClaudeSession.Status s = session().status();
		if (s ==ClaudeSession.Status.DONE || s == ClaudeSession.Status.ERROR) {
			session().acknowledge(); // You're looking at it, so the HUD light can go back to idle.
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false; // Keep the world (and Claude) running while the laptop is open.
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, width, height, 0x80000000);

		// Window and title bar.
		g.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF3A3B40);
		g.fill(left, top, right, bottom, BG_WINDOW);
		g.fill(left, top, right, top + 20, BG_TITLE);
		StatusHud.drawStatusLight(g, font, session(), left + 10, top + 9, false); // Level with the middle of "Claude".
		g.text(font, "Claude", left + 20, top + 6, TEXT, false);
		String status = StatusHud.statusText(session());
		g.text(font, status, right - 100 - font.width(status), top + 6, StatusHud.statusColor(session().status()), false);
		String voice = VoiceInput.statusLine();
		if (voice == null && System.currentTimeMillis() < voiceNoteUntil) {
			voice = voiceNote;
		}
		if (voice != null) {
			int vx = left + 20 + font.width("Claude") + 12;
			int maxW = right - 100 - font.width(status) - 8 - vx;
			g.text(font, font.plainSubstrByWidth(voice, Math.max(0, maxW)), vx, top + 6,
					VoiceInput.state() == VoiceInput.State.RECORDING ? 0xFFE5534B : TEXT_DIM, false);
		}

		ClaudeSession.PermissionRequest pr = session().pendingPermission();
		boolean questionBar = pr == null && session().status() == ClaudeSession.Status.NEEDS_YOU && !session().question().isBlank();
		drawTabs(g, mouseX, mouseY);
		chatTop = top + 24 + TAB_H;
		chatBottom = bottom - (pr != null || questionBar ? 52 : 28);

		if (pr != null) {
			g.fill(left + 4, bottom - 50, right - 4, bottom - 26, 0x40F2C94C);
			g.text(font, "Claude wants to use " + pr.toolName(), left + 8, bottom - 47, StatusHud.YELLOW, false);
			String summary = Notifier.oneLine(pr.summary(), 200);
			FormattedCharSequence first = font.split(FormattedText.of(summary), right - left - 120).getFirst();
			g.text(font, first, left + 8, bottom - 37, TEXT_DIM, false);
		} else if (questionBar) {
			g.fill(left + 4, bottom - 50, right - 4, bottom - 26, 0x30F2C94C);
			g.text(font, "Claude is asking:", left + 8, bottom - 47, StatusHud.YELLOW, false);
			FormattedCharSequence first = font.split(FormattedText.of(Notifier.oneLine(session().question(), 300)), right - left - 16).getFirst();
			g.text(font, first, left + 8, bottom - 37, TEXT, false);
		}

		drawTranscript(g);
	}

	private void showTabNote(String note) {
		tabNote = note;
		tabNoteUntil = System.currentTimeMillis() + 4000;
	}

	/** Left and right edge of tab {@code i} of {@code n}. */
	private int[] tabBounds(int i, int n) {
		int w = Math.min(TAB_MAX_W, (right - left - 8) / Math.max(1, n));
		int x0 = left + 4 + i * w;
		return new int[] {x0, x0 + w - 2};
	}

	/** Middle of tab {@code i}'s label, or of its ×, in GUI coordinates. Used by the game test. */
	public int[] tabClickPoint(int i, boolean onClose) {
		int[] b = tabBounds(i, ClaudeTabs.all().size());
		return new int[] {onClose ? b[1] - 6 : (b[0] + b[1]) / 2, top + 21 + TAB_H / 2};
	}

	private boolean overClose(int[] b, double mouseX) {
		return mouseX >= b[1] - 11 && mouseX < b[1];
	}

	private void drawTabs(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		List<ClaudeSession> tabs = ClaudeTabs.all();
		int activeIndex = ClaudeTabs.activeIndex();
		int y0 = top + 21;
		int y1 = y0 + TAB_H;
		g.fill(left, top + 20, right, y1 + 1, 0xFF232427);
		for (int i = 0; i < tabs.size(); i++) {
			ClaudeSession tab = tabs.get(i);
			int[] b = tabBounds(i, tabs.size());
			boolean active = i == activeIndex;
			boolean hover = mouseX >= b[0] && mouseX < b[1] && mouseY >= y0 && mouseY < y1;
			g.fill(b[0], y0, b[1], y1, active ? 0xFF1E1F22 : hover ? 0xFF34353A : 0xFF2A2B2F);
			// A tab that finished while you were on another one gets a green top bar until you open it.
			boolean finished = !active && tab.status() == ClaudeSession.Status.DONE;
			if (active) {
				g.fill(b[0], y0, b[1], y0 + 1, StatusHud.CLAUDE_ORANGE);
			} else if (finished) {
				g.fill(b[0], y0, b[1], y0 + 1, StatusHud.statusColor(ClaudeSession.Status.DONE));
			}
			int textX = b[0] + 4;
			if (tab.status() != ClaudeSession.Status.IDLE && !finished) {
				// Small light so you can see a tab working or waiting while you look at another.
				g.fill(textX, y0 + 5, textX + 4, y0 + 9, StatusHud.statusColor(tab.status()));
				textX += 7;
			}
			String label = font.plainSubstrByWidth(tab.title(), b[1] - 13 - textX);
			g.text(font, label, textX, y0 + 3, active ? TEXT : TEXT_DIM, false);
			boolean closeHover = hover && overClose(b, mouseX);
			g.text(font, "×", b[1] - 9, y0 + 3, closeHover ? 0xFFE5534B : TEXT_DIM, false);
		}
		if (!tabNote.isEmpty() && System.currentTimeMillis() < tabNoteUntil) {
			g.text(font, tabNote, left + 8, y1 + 4, StatusHud.YELLOW, false);
		}
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
		int y0 = top + 21;
		// A little taller than the tabs themselves, so a click on the edge still counts.
		if (event.y() >= y0 - 2 && event.y() < y0 + TAB_H + 2) {
			List<ClaudeSession> tabs = ClaudeTabs.all();
			for (int i = 0; i < tabs.size(); i++) {
				int[] b = tabBounds(i, tabs.size());
				if (event.x() >= b[0] && event.x() < b[1]) {
					// Middle-click or the × closes the tab for good; a normal click switches to it.
					// 26.x numbers mouse buttons from 1 (left = 1, middle = 2), not GLFW's 0.
					int button = event.button();
					if (button == InputConstants.MOUSE_BUTTON_MIDDLE
							|| (button == InputConstants.MOUSE_BUTTON_LEFT && overClose(b, event.x()))) {
						net.minecraft.client.gui.components.AbstractWidget.playButtonClickSound(minecraft.getSoundManager());
						ClaudeTabs.close(i);
					} else if (button == InputConstants.MOUSE_BUTTON_LEFT) {
						// Same click as the laptop's buttons.
						net.minecraft.client.gui.components.AbstractWidget.playButtonClickSound(minecraft.getSoundManager());
						ClaudeTabs.select(i);
					}
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void drawTranscript(GuiGraphicsExtractor g) {
		if (shownTab != session()) {
			shownTab = session();
			builtRevision = -1;
			scrollFromBottom = 0;
			shownTab.acknowledge();
		}
		if (ClaudeSession.setup() != ClaudeSession.Setup.READY) {
			drawSetup(g);
			return;
		}
		int textWidth = right - left - 24;
		if (session().revision() != builtRevision || textWidth != builtWidth) {
			rebuildLines(textWidth);
		}
		int visible = Math.max(1, (chatBottom - chatTop) / font.lineHeight);
		scrollFromBottom = Math.min(scrollFromBottom, Math.max(0, lines.size() - visible));
		int end = lines.size() - scrollFromBottom;
		int start = Math.max(0, end - visible);

		g.enableScissor(left, chatTop, right, chatBottom);
		int y = chatBottom - (end - start) * font.lineHeight;
		for (int i = start; i < end; i++) {
			Line line = lines.get(i);
			if (line.bubbleColor() != 0) {
				g.fill(line.x() - 3, y - 1, line.x() + font.width(line.text()) + 3, y + font.lineHeight, line.bubbleColor());
			}
			g.text(font, line.text(), line.x(), y, line.color(), false);
			y += font.lineHeight;
		}
		g.disableScissor();

		if (lines.isEmpty()) {
			g.centeredText(font, "How can I help you today?", (left + right) / 2, (chatTop + chatBottom) / 2 - 10, TEXT);
			g.centeredText(font, "Claude works in " + ClaudeConfig.get().resolvedWorkingDirectory().getFileName(),
					(left + right) / 2, (chatTop + chatBottom) / 2 + 4, TEXT_DIM);
		}
		if (scrollFromBottom > 0) {
			g.text(font, "↓ " + scrollFromBottom + " more", right - 70, chatBottom - 10, TEXT_DIM, true);
		}
	}

	private void rebuildLines(int textWidth) {
		lines.clear();
		builtRevision = session().revision();
		builtWidth = textWidth;
		ClaudeSession.Kind previous = null;
		for (ClaudeSession.Entry e : session().transcript()) {
			boolean newSpeaker = previous == null || (e.kind() == ClaudeSession.Kind.USER) != (previous == ClaudeSession.Kind.USER);
			if (previous != null && newSpeaker) {
				lines.add(new Line(FormattedCharSequence.EMPTY, TEXT, left, 0));
			}
			previous = e.kind();
			switch (e.kind()) {
				case USER -> {
					int maxW = textWidth * 3 / 4;
					for (FormattedCharSequence seq : font.split(FormattedText.of(e.text()), maxW)) {
						lines.add(new Line(seq, TEXT, right - 12 - font.width(seq), 0));
					}
				}
				case CLAUDE -> {
					for (String paragraph : e.text().split("\n")) {
						String p = paragraph.startsWith("```") ? "" : paragraph;
						for (FormattedCharSequence seq : font.split(FormattedText.of(p.isEmpty() ? " " : p), textWidth)) {
							lines.add(new Line(seq, TEXT, left + 12, 0));
						}
					}
				}
				case TOOL -> addWrapped("⚙ " + e.text(), TEXT_DIM, textWidth);
				case INFO -> addWrapped(e.text(), TEXT_DIM, textWidth);
				case ERROR -> addWrapped("⚠ " + e.text(), StatusHud.RED, textWidth);
			}
		}
		if (session().status() == ClaudeSession.Status.WORKING) {
			lines.add(new Line(FormattedCharSequence.EMPTY, TEXT, left, 0));
			addWrapped("Claude is working…", StatusHud.CLAUDE_ORANGE, textWidth);
		}
	}

	private void addWrapped(String text, int color, int textWidth) {
		for (FormattedCharSequence seq : font.split(FormattedText.of(text), textWidth)) {
			lines.add(new Line(seq, color, left + 12, 0));
		}
	}
}
