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

	private final ClaudeSession session = ClaudeSession.get();

	private EditBox input;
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
			session.newConversation();
			scrollFromBottom = 0;
		}).bounds(right - 92, top + 3, 42, 14).build());
		stopButton = addRenderableWidget(Button.builder(Component.literal("Stop"), b -> session.interrupt())
				.bounds(right - 46, top + 3, 42, 14).build());

		String previous = input == null ? "" : input.getValue();
		input = new EditBox(font, left + 6, bottom - 22, w - 62, 18, Component.literal("Message Claude"));
		input.setMaxLength(8000);
		input.setHint(Component.literal("Type to message Claude · " + ClaudeCraftClient.openKeyName() + " or Esc to close"));
		input.setValue(previous);
		addRenderableWidget(input);
		sendButton = addRenderableWidget(Button.builder(Component.literal("Send"), b -> submit())
				.bounds(right - 52, bottom - 22, 46, 18).build());

		allowButton = addRenderableWidget(Button.builder(Component.literal("Allow"), b -> session.answerPermission(true))
				.bounds(right - 104, bottom - 46, 48, 18).build());
		denyButton = addRenderableWidget(Button.builder(Component.literal("Deny"), b -> session.answerPermission(false))
				.bounds(right - 52, bottom - 46, 46, 18).build());

		// Setup buttons, shown in the middle of the window until Claude Code is installed and signed in.
		int mid = (left + right) / 2;
		int buttonY = setupButtonY();
		installButton = addRenderableWidget(Button.builder(Component.literal("Install Claude Code"),
						b -> net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(ClaudeSession.INSTALL_URL)))
				.bounds(mid - 124, buttonY, 120, 20).build());
		signInButton = addRenderableWidget(Button.builder(Component.literal("Sign in"), b -> {
			setupNote = session.openSignInTerminal()
					? "A terminal opened. Finish signing in there, then press Try again."
					: "Couldn't open a terminal. Open one yourself and run: claude auth login";
		}).bounds(mid - 124, buttonY, 120, 20).build());
		retryButton = addRenderableWidget(Button.builder(Component.literal("Try again"), b -> {
			setupNote = "";
			session.checkSetup(null);
		}).bounds(mid + 4, buttonY, 120, 20).build());

		// The message box starts unselected so the open/close key can close the laptop.
		// Typing any other character selects it automatically (see charTyped).
		builtWidth = -1;
		session.acknowledge();
		if (session.setup() != ClaudeSession.Setup.READY) {
			session.checkSetup(null);
		}
		// Set the buttons' state now, so Allow/Deny/Stop don't flash as usable until the first tick.
		updateButtons();
	}

	private void updateButtons() {
		boolean asking = session.pendingPermission() != null;
		allowButton.visible = asking;
		denyButton.visible = asking;
		ClaudeSession.Status s = session.status();
		stopButton.active = s == ClaudeSession.Status.WORKING || s == ClaudeSession.Status.NEEDS_YOU;

		ClaudeSession.Setup setup = session.setup();
		boolean ready = setup == ClaudeSession.Setup.READY;
		installButton.visible = setup == ClaudeSession.Setup.NOT_INSTALLED;
		signInButton.visible = setup == ClaudeSession.Setup.NOT_LOGGED_IN;
		retryButton.visible = setup == ClaudeSession.Setup.NOT_INSTALLED || setup == ClaudeSession.Setup.NOT_LOGGED_IN;
		retryButton.active = !session.isCheckingSetup();
		input.active = ready;
		input.setEditable(ready);
		sendButton.active = ready;
	}

	private int setupButtonY() {
		return (top + 24 + bottom - 28) / 2 + 24;
	}

	/** Steps shown in place of the conversation until Claude Code is installed and signed in. */
	private void drawSetup(GuiGraphicsExtractor g) {
		ClaudeSession.Setup setup = session.setup();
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
		String note = session.isCheckingSetup() ? "Checking…" : setupNote;
		if (!note.isEmpty()) {
			for (FormattedCharSequence seq : font.split(FormattedText.of(note), textWidth)) {
				g.text(font, seq, mid - font.width(seq) / 2, setupButtonY() + 28, TEXT_DIM, false);
			}
		}
	}

	private void submit() {
		String text = input.getValue();
		if (!text.isBlank()) {
			session.send(text);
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
			setFocused(input);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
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
		ClaudeSession.Status s = session.status();
		if (s ==ClaudeSession.Status.DONE || s == ClaudeSession.Status.ERROR) {
			session.acknowledge(); // You're looking at it, so the HUD light can go back to idle.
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
		StatusHud.drawStatusLight(g, font, session, left + 10, top + 10, false);
		g.text(font, "Claude", left + 20, top + 6, TEXT, false);
		String status = StatusHud.statusText(session);
		g.text(font, status, right - 100 - font.width(status), top + 6, StatusHud.statusColor(session.status()), false);

		ClaudeSession.PermissionRequest pr = session.pendingPermission();
		boolean questionBar = pr == null && session.status() == ClaudeSession.Status.NEEDS_YOU && !session.question().isBlank();
		chatTop = top + 24;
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
			FormattedCharSequence first = font.split(FormattedText.of(Notifier.oneLine(session.question(), 300)), right - left - 16).getFirst();
			g.text(font, first, left + 8, bottom - 37, TEXT, false);
		}

		drawTranscript(g);
	}

	private void drawTranscript(GuiGraphicsExtractor g) {
		if (session.setup() != ClaudeSession.Setup.READY) {
			drawSetup(g);
			return;
		}
		int textWidth = right - left - 24;
		if (session.revision() != builtRevision || textWidth != builtWidth) {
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
		builtRevision = session.revision();
		builtWidth = textWidth;
		ClaudeSession.Kind previous = null;
		for (ClaudeSession.Entry e : session.transcript()) {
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
		if (session.status() == ClaudeSession.Status.WORKING) {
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
