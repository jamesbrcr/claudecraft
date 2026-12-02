package dev.claudecraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.claudecraft.ClaudeCraft;
import net.minecraft.client.Minecraft;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runs the Claude Code CLI ({@code claude -p}) as a child process and talks to it with
 * newline-delimited JSON on stdin/stdout. Because it is the real Claude Code, it uses your
 * own login and subscription, not API billing.
 *
 * <p>Everything here is client side: nothing is sent to the Minecraft server.
 */
public final class ClaudeSession {
	public enum Status { IDLE, WORKING, NEEDS_YOU, DONE, ERROR }

	public enum Kind { USER, CLAUDE, TOOL, INFO, ERROR }

	public record Entry(Kind kind, String text) { }

	public record PermissionRequest(String requestId, String toolName, String summary, JsonObject input) { }

	/** Whether Claude Code is installed and signed in. The laptop shows setup steps unless READY. */
	public enum Setup { UNKNOWN, READY, NOT_INSTALLED, NOT_LOGGED_IN }

	/** Where the laptop's Install button sends you. */
	public static final String INSTALL_URL = "https://code.claude.com/docs/en/quickstart";

	private static final String SYSTEM_PROMPT =
			"You are being used from inside Minecraft through the ClaudeCraft mod. The user reads your replies "
					+ "on a small in-game laptop screen while they play, so keep replies short and use plain text with "
					+ "very little markdown. When you need the user to decide something, ask one clear question.";

	/** The conversation in the laptop's selected tab. */
	public static ClaudeSession get() {
		return ClaudeTabs.active();
	}

	private final List<Entry> transcript = new CopyOnWriteArrayList<>();
	private final Deque<String> stderrTail = new ArrayDeque<>();
	private final Object lock = new Object();

	private volatile Status status = Status.IDLE;
	private volatile PermissionRequest pendingPermission;
	private volatile String question = "";
	private volatile String lastReply = "";
	private volatile int revision;
	/** Claude Code session to resume (--resume), so the tab survives game restarts. Empty until Claude starts. */
	private volatile String sessionId;
	/** Tab label: the start of your first message. */
	private volatile String title;

	// Install / sign-in state is about this computer, so it's shared by every tab.
	private static volatile Setup setup = Setup.UNKNOWN;
	private static volatile boolean checkingSetup;

	private Process process;
	private BufferedWriter stdin;
	private boolean turnBlocked;
	private boolean interrupted;

	ClaudeSession(String sessionId, String title) {
		this.sessionId = sessionId == null ? "" : sessionId;
		this.title = title == null || title.isBlank() ? DEFAULT_TITLE : title;
	}

	static final String DEFAULT_TITLE = "New chat";

	public String sessionId() {
		return sessionId;
	}

	public String title() {
		return title;
	}

	/** Adds a grey info line to this tab's conversation. */
	void info(String text) {
		add(Kind.INFO, text);
	}

	// ----------------------------------------------------------------------------------------
	// Read-only state for the UI
	// ----------------------------------------------------------------------------------------

	public Status status() {
		return status;
	}

	public List<Entry> transcript() {
		return transcript;
	}

	public PermissionRequest pendingPermission() {
		return pendingPermission;
	}

	/** The question Claude ended its turn with, when status is NEEDS_YOU. */
	public String question() {
		return question;
	}

	/** Increments whenever anything visible changes, so screens know to re-layout. */
	public int revision() {
		return revision;
	}

	public static Setup setup() {
		return setup;
	}

	public static boolean isCheckingSetup() {
		return checkingSetup;
	}

	public boolean isRunning() {
		synchronized (lock) {
			return process != null && process.isAlive();
		}
	}

	// ----------------------------------------------------------------------------------------
	// Actions
	// ----------------------------------------------------------------------------------------

	/** Sends a message. If Claude is waiting on a permission request, the message denies it and is passed on as guidance. */
	public void send(String text) {
		String message = text == null ? "" : text.strip();
		if (message.isEmpty()) {
			return;
		}
		PermissionRequest pending = pendingPermission;
		if (pending != null) {
			add(Kind.USER, message);
			respondToPermission(pending, false, "The user declined this and said: " + message);
			return;
		}
		add(Kind.USER, message);
		if (DEFAULT_TITLE.equals(title)) {
			title = Notifier.oneLine(message, 40);
			ClaudeTabs.save();
		}
		if (reloadWhenIdle && status != Status.WORKING && status != Status.NEEDS_YOU) {
			reloadWhenIdle = false;
			stopProcess();
		}
		try {
			ensureStarted();
			JsonObject inner = new JsonObject();
			inner.addProperty("role", "user");
			inner.addProperty("content", message);
			JsonObject msg = new JsonObject();
			msg.addProperty("type", "user");
			msg.add("message", inner);
			write(msg);
			question = "";
			setStatus(Status.WORKING);
		} catch (IOException e) {
			ClaudeCraft.LOGGER.warn("Could not start Claude Code", e);
			setSetup(Setup.NOT_INSTALLED);
			fail("Claude Code isn't installed on this computer. Open the laptop for setup steps.");
		}
	}

	/**
	 * Checks in the background whether Claude Code is installed and signed in, using
	 * {@code claude auth status}. {@code then} runs on the game thread with the result.
	 */
	public static void checkSetup(java.util.function.Consumer<Setup> then) {
		if (checkingSetup) {
			return;
		}
		checkingSetup = true;
		Thread t = new Thread(() -> {
			Setup result = runAuthStatus();
			checkingSetup = false;
			setSetup(result);
			if (then != null) {
				Minecraft.getInstance().execute(() -> then.accept(result));
			}
		}, "ClaudeCraft-setup-check");
		t.setDaemon(true);
		t.start();
	}

	private static Setup runAuthStatus() {
		ClaudeConfig cfg = ClaudeConfig.get();
		try {
			ProcessBuilder pb = new ProcessBuilder(resolveClaudeExecutable(cfg), "auth", "status").redirectErrorStream(true);
			addInstallFoldersToPath(pb);
			Process p = pb.start();
			p.getOutputStream().close();
			String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return Setup.READY; // Can't tell; let a real message find out.
			}
			int brace = out.indexOf('{');
			if (brace >= 0) {
				JsonObject json = JsonParser.parseString(out.substring(brace)).getAsJsonObject();
				if (json.has("loggedIn")) {
					return json.get("loggedIn").getAsBoolean() ? Setup.READY : Setup.NOT_LOGGED_IN;
				}
			}
			// Older Claude Code without "auth status": assume fine, and catch a login error when sending.
			return Setup.READY;
		} catch (IOException e) {
			return Setup.NOT_INSTALLED;
		} catch (Exception e) {
			ClaudeCraft.LOGGER.debug("Could not read claude auth status", e);
			return Setup.READY;
		}
	}

	/**
	 * Opens a terminal window running {@code claude auth login}, which signs you in through your browser.
	 * Returns false if no terminal could be opened.
	 */
	public static boolean openSignInTerminal() {
		String exe = resolveClaudeExecutable(ClaudeConfig.get());
		String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
		List<List<String>> attempts = new ArrayList<>();
		if (os.startsWith("windows")) {
			// "claude" is found through PATH (set below) so paths with spaces don't need quoting.
			attempts.add(List.of("cmd", "/c", "start", "cmd", "/k", "claude", "auth", "login"));
		} else if (os.contains("mac")) {
			String script = "'" + exe.replace("'", "'\\''") + "' auth login";
			attempts.add(List.of("osascript",
					"-e", "tell application \"Terminal\" to activate",
					"-e", "tell application \"Terminal\" to do script \"" + script.replace("\\", "\\\\").replace("\"", "\\\"") + "\""));
		} else {
			attempts.add(List.of("x-terminal-emulator", "-e", exe, "auth", "login"));
			attempts.add(List.of("gnome-terminal", "--", exe, "auth", "login"));
			attempts.add(List.of("konsole", "-e", exe, "auth", "login"));
			attempts.add(List.of("xfce4-terminal", "-x", exe, "auth", "login"));
			attempts.add(List.of("xterm", "-e", exe, "auth", "login"));
		}
		for (List<String> cmd : attempts) {
			try {
				ProcessBuilder pb = new ProcessBuilder(cmd);
				addInstallFoldersToPath(pb);
				Path exeDir = Path.of(exe).getParent();
				if (exeDir != null) {
					pb.environment().put("PATH", exeDir + File.pathSeparator + pb.environment().getOrDefault("PATH", ""));
				}
				pb.start();
				return true;
			} catch (IOException e) {
				ClaudeCraft.LOGGER.debug("Could not open terminal with {}", cmd, e);
			}
		}
		return false;
	}

	private static void setSetup(Setup s) {
		setup = s;
	}

	public void answerPermission(boolean allow) {
		PermissionRequest pending = pendingPermission;
		if (pending != null) {
			respondToPermission(pending, allow, "The user denied this from inside Minecraft.");
		}
	}

	/** Stops the current turn, like pressing Esc in Claude Code. */
	public void interrupt() {
		if (!isRunning() || (status != Status.WORKING && status != Status.NEEDS_YOU)) {
			return;
		}
		PermissionRequest pending = pendingPermission;
		if (pending != null) {
			respondToPermission(pending, false, "The user stopped this turn.");
		}
		synchronized (lock) {
			interrupted = true;
		}
		JsonObject request = new JsonObject();
		request.addProperty("subtype", "interrupt");
		JsonObject msg = new JsonObject();
		msg.addProperty("type", "control_request");
		msg.addProperty("request_id", UUID.randomUUID().toString());
		msg.add("request", request);
		try {
			write(msg);
			add(Kind.INFO, "Stopping…");
		} catch (IOException e) {
			stopProcess();
			setStatus(Status.IDLE);
		}
	}

	/**
	 * Applies changed settings (like extra folders) by restarting Claude Code on the next message,
	 * resuming the same conversation.
	 */
	public void reloadSettingsKeepingConversation() {
		if (status == Status.WORKING || status == Status.NEEDS_YOU) {
			reloadWhenIdle = true; // Don't cut off a running turn; restart before the next message instead.
			return;
		}
		stopProcess();
		pendingPermission = null;
	}

	private volatile boolean reloadWhenIdle;

	/** Called when you look at the reply, so the green "done" light goes back to idle. */
	public void acknowledge() {
		if (status == Status.DONE || status == Status.ERROR) {
			setStatus(Status.IDLE);
		}
	}

	/** Stops Claude Code for this tab. Used when the tab is closed or the game quits. */
	public void shutdown() {
		stopProcess();
		pendingPermission = null;
	}

	// ----------------------------------------------------------------------------------------
	// Process management
	// ----------------------------------------------------------------------------------------

	private void ensureStarted() throws IOException {
		synchronized (lock) {
			if (process != null && process.isAlive()) {
				return;
			}
			ClaudeConfig cfg = ClaudeConfig.get();
			Path workDir = cfg.resolvedWorkingDirectory();
			Files.createDirectories(workDir);

			List<String> cmd = new ArrayList<>(List.of(
					resolveClaudeExecutable(cfg),
					"-p",
					"--input-format", "stream-json",
					"--output-format", "stream-json",
					"--verbose",
					"--permission-prompt-tool", "stdio",
					"--permission-mode", cfg.permissionMode == null || cfg.permissionMode.isBlank() ? "manual" : cfg.permissionMode,
					"--append-system-prompt", SYSTEM_PROMPT));
			for (Path extra : cfg.resolvedExtraDirectories()) {
				cmd.add("--add-dir");
				cmd.add(extra.toString());
			}
			if (cfg.model != null && !cfg.model.isBlank()) {
				cmd.add("--model");
				cmd.add(cfg.model);
			}
			if (!sessionId.isBlank()) {
				cmd.add("--resume");
				cmd.add(sessionId);
			}

			ProcessBuilder pb = new ProcessBuilder(cmd).directory(workDir.toFile());
			addInstallFoldersToPath(pb);

			ClaudeCraft.LOGGER.info("Starting Claude Code in {}", workDir);
			process = pb.start();
			stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
			stderrTail.clear();
			turnBlocked = false;
			interrupted = false;

			Process p = process;
			Thread out = new Thread(() -> readStdout(p), "ClaudeCraft-stdout");
			out.setDaemon(true);
			out.start();
			Thread err = new Thread(() -> readStderr(p), "ClaudeCraft-stderr");
			err.setDaemon(true);
			err.start();
		}
	}

	/** Launchers often start Minecraft with a minimal PATH, so add the usual install folders. */
	private static void addInstallFoldersToPath(ProcessBuilder pb) {
		Map<String, String> env = pb.environment();
		String home = System.getProperty("user.home");
		String path = env.getOrDefault("PATH", env.getOrDefault("Path", "/usr/bin:/bin"));
		env.put("PATH", String.join(File.pathSeparator,
				Path.of(home, ".local", "bin").toString(), Path.of(home, ".claude", "local").toString(),
				"/opt/homebrew/bin", "/usr/local/bin", path));
	}

	private static String resolveClaudeExecutable(ClaudeConfig cfg) {
		if (cfg.claudePath != null && !cfg.claudePath.isBlank()) {
			return cfg.claudePath;
		}
		String home = System.getProperty("user.home");
		if (System.getProperty("os.name", "").toLowerCase().startsWith("windows")) {
			String appData = System.getenv("APPDATA");
			List<String> winCandidates = new ArrayList<>(List.of(
					home + "\\.local\\bin\\claude.exe",
					home + "\\.claude\\local\\claude.exe"));
			if (appData != null) {
				winCandidates.add(appData + "\\npm\\claude.cmd");
			}
			for (String candidate : winCandidates) {
				if (Files.isRegularFile(Path.of(candidate))) {
					return candidate;
				}
			}
			return "claude.exe";
		}
		for (String candidate : List.of(
				home + "/.local/bin/claude",
				home + "/.claude/local/claude",
				"/opt/homebrew/bin/claude",
				"/usr/local/bin/claude")) {
			if (Files.isExecutable(Path.of(candidate))) {
				return candidate;
			}
		}
		return "claude";
	}

	private void stopProcess() {
		synchronized (lock) {
			if (process != null) {
				try {
					stdin.close();
				} catch (IOException ignored) {
				}
				process.destroy();
				process = null;
				stdin = null;
			}
		}
	}

	private void write(JsonObject json) throws IOException {
		synchronized (lock) {
			if (stdin == null) {
				throw new IOException("Claude Code is not running");
			}
			stdin.write(json.toString());
			stdin.write("\n");
			stdin.flush();
		}
	}

	private void readStdout(Process p) {
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				try {
					JsonElement el = JsonParser.parseString(line);
					if (el.isJsonObject()) {
						handleEvent(el.getAsJsonObject());
					}
				} catch (Exception e) {
					ClaudeCraft.LOGGER.debug("Ignoring non-JSON line from claude: {}", line);
				}
			}
		} catch (IOException ignored) {
		}
		onProcessExit(p);
	}

	private void readStderr(Process p) {
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				synchronized (stderrTail) {
					stderrTail.addLast(line);
					while (stderrTail.size() > 8) {
						stderrTail.removeFirst();
					}
				}
			}
		} catch (IOException ignored) {
		}
	}

	private void onProcessExit(Process p) {
		boolean wasCurrent;
		synchronized (lock) {
			wasCurrent = process == p;
			if (wasCurrent) {
				process = null;
				stdin = null;
			}
		}
		if (!wasCurrent) {
			return; // We stopped it on purpose.
		}
		pendingPermission = null;
		if (status == Status.WORKING || status == Status.NEEDS_YOU) {
			String err;
			synchronized (stderrTail) {
				err = String.join("\n", stderrTail);
			}
			if (!sessionId.isBlank() && err.toLowerCase().contains("session")) {
				// The saved session could not be resumed; start a fresh one next time.
				sessionId = "";
				ClaudeTabs.save();
			}
			fail("Claude Code exited unexpectedly." + (err.isBlank() ? "" : "\n" + err));
		}
	}

	// ----------------------------------------------------------------------------------------
	// Event handling (runs on the stdout reader thread)
	// ----------------------------------------------------------------------------------------

	private void handleEvent(JsonObject event) {
		String type = str(event, "type");
		switch (type) {
			case "system" -> handleSystem(event);
			case "assistant" -> handleAssistant(event);
			case "control_request" -> handleControlRequest(event);
			case "result" -> handleResult(event);
			default -> { }
		}
	}

	private void handleSystem(JsonObject event) {
		String subtype = str(event, "subtype");
		if (subtype.equals("init")) {
			saveSessionId(str(event, "session_id"));
		} else if (subtype.equals("post_turn_summary")) {
			if (str(event, "status_category").equals("blocked")) {
				synchronized (lock) {
					turnBlocked = true;
				}
				String needs = str(event, "needs_action");
				question = needs.isBlank() ? str(event, "status_detail") : needs;
			}
		}
	}

	private void handleAssistant(JsonObject event) {
		if (event.has("parent_tool_use_id") && !event.get("parent_tool_use_id").isJsonNull()) {
			return; // Messages from subagents; only show the main conversation.
		}
		if (str(event, "error").equals("authentication_failed")) {
			setSetup(Setup.NOT_LOGGED_IN); // "Not logged in · Please run /login"; the result shows a friendlier error.
			return;
		}
		JsonObject message = obj(event, "message");
		if (message == null || !message.has("content") || !message.get("content").isJsonArray()) {
			return;
		}
		JsonArray content = message.getAsJsonArray("content");
		for (JsonElement el : content) {
			if (!el.isJsonObject()) {
				continue;
			}
			JsonObject block = el.getAsJsonObject();
			switch (str(block, "type")) {
				case "text" -> {
					String text = str(block, "text").strip();
					if (!text.isEmpty()) {
						lastReply = text;
						add(Kind.CLAUDE, text);
					}
				}
				case "tool_use" -> add(Kind.TOOL, describeTool(str(block, "name"), obj(block, "input")));
				default -> { }
			}
		}
	}

	private void handleControlRequest(JsonObject event) {
		String requestId = str(event, "request_id");
		JsonObject request = obj(event, "request");
		if (request != null && str(request, "subtype").equals("can_use_tool")) {
			String tool = str(request, "display_name");
			if (tool.isBlank()) {
				tool = str(request, "tool_name");
			}
			JsonObject input = obj(request, "input");
			PermissionRequest pr = new PermissionRequest(requestId, tool,
					describeTool(str(request, "tool_name"), input), input == null ? new JsonObject() : input);
			pendingPermission = pr;
			setStatus(Status.NEEDS_YOU);
			notifyPlayer(Status.NEEDS_YOU, "Claude needs permission", pr.summary());
			return;
		}
		// Anything we don't support gets an error reply so Claude Code doesn't wait forever.
		JsonObject response = new JsonObject();
		response.addProperty("subtype", "error");
		response.addProperty("request_id", requestId);
		response.addProperty("error", "Not supported by ClaudeCraft");
		JsonObject msg = new JsonObject();
		msg.addProperty("type", "control_response");
		msg.add("response", response);
		try {
			write(msg);
		} catch (IOException ignored) {
		}
	}

	private void handleResult(JsonObject event) {
		saveSessionId(str(event, "session_id"));
		pendingPermission = null;
		boolean blocked;
		boolean wasInterrupted;
		synchronized (lock) {
			blocked = turnBlocked;
			wasInterrupted = interrupted;
			turnBlocked = false;
			interrupted = false;
		}
		boolean isError = event.has("is_error") && event.get("is_error").getAsBoolean();

		if (wasInterrupted) {
			add(Kind.INFO, "Stopped.");
			setStatus(Status.IDLE);
		} else if (isError && (setup == Setup.NOT_LOGGED_IN || str(event, "result").contains("Not logged in"))) {
			setSetup(Setup.NOT_LOGGED_IN);
			stopProcess(); // Start a fresh process after signing in.
			fail("Claude Code isn't signed in. Open the laptop to sign in.");
		} else if (isError) {
			String msg = str(event, "result");
			if (msg.isBlank()) {
				msg = "Claude Code reported an error (" + str(event, "subtype") + ").";
			}
			fail(msg);
		} else if (blocked) {
			setStatus(Status.NEEDS_YOU);
			notifyPlayer(Status.NEEDS_YOU, "Claude has a question", question.isBlank() ? lastReply : question);
		} else {
			setStatus(Status.DONE);
			notifyPlayer(Status.DONE, "Claude is done", lastReply);
		}
	}

	private void respondToPermission(PermissionRequest pr, boolean allow, String denyMessage) {
		pendingPermission = null;
		JsonObject decision = new JsonObject();
		if (allow) {
			decision.addProperty("behavior", "allow");
			decision.add("updatedInput", pr.input());
		} else {
			decision.addProperty("behavior", "deny");
			decision.addProperty("message", denyMessage);
		}
		JsonObject response = new JsonObject();
		response.addProperty("subtype", "success");
		response.addProperty("request_id", pr.requestId());
		response.add("response", decision);
		JsonObject msg = new JsonObject();
		msg.addProperty("type", "control_response");
		msg.add("response", response);
		try {
			write(msg);
			add(Kind.INFO, (allow ? "Allowed: " : "Denied: ") + pr.summary());
			setStatus(Status.WORKING);
		} catch (IOException e) {
			fail("Lost connection to Claude Code: " + e.getMessage());
		}
	}

	// ----------------------------------------------------------------------------------------
	// Helpers
	// ----------------------------------------------------------------------------------------

	private void saveSessionId(String id) {
		if (id.isBlank()) {
			return;
		}
		if (!id.equals(sessionId)) {
			sessionId = id;
			ClaudeTabs.save();
		}
	}

	private void fail(String message) {
		add(Kind.ERROR, message);
		setStatus(Status.ERROR);
		notifyPlayer(Status.ERROR, "Claude hit a problem", message);
	}

	private void add(Kind kind, String text) {
		transcript.add(new Entry(kind, text));
		while (transcript.size() > 400) {
			transcript.remove(0);
		}
		revision++;
	}

	private void setStatus(Status s) {
		status = s;
		revision++;
	}

	private void notifyPlayer(Status status, String title, String body) {
		Minecraft.getInstance().execute(() -> Notifier.notify(this, status, title, body));
	}

	static String describeTool(String name, JsonObject input) {
		String detail = "";
		if (input != null) {
			for (String key : List.of("command", "file_path", "notebook_path", "pattern", "query", "url", "description", "prompt")) {
				String v = str(input, key);
				if (!v.isBlank()) {
					detail = key.equals("file_path") || key.equals("notebook_path") ? Path.of(v).getFileName().toString() : v;
					break;
				}
			}
		}
		detail = detail.replace('\n', ' ');
		if (detail.length() > 120) {
			detail = detail.substring(0, 117) + "…";
		}
		return detail.isEmpty() ? name : name + ": " + detail;
	}

	private static String str(JsonObject o, String key) {
		if (o == null || !o.has(key)) {
			return "";
		}
		JsonElement el = o.get(key);
		return el.isJsonPrimitive() ? el.getAsString() : "";
	}

	private static JsonObject obj(JsonObject o, String key) {
		if (o == null || !o.has(key) || !o.get(key).isJsonObject()) {
			return null;
		}
		return o.getAsJsonObject(key);
	}
}
