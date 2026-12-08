package dev.claudecraft.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.claudecraft.ClaudeCraft;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings stored in .minecraft/config/claudecraft.json. */
public final class ClaudeConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("claudecraft.json");
	private static ClaudeConfig instance;

	/** Full path to the claude CLI. Empty means look in the usual install locations, then PATH. */
	public String claudePath = "";
	/** Folder Claude works in. Empty means .minecraft/claudecraft-workspace. */
	public String workingDirectory = "";
	/** Extra folders Claude may read and edit (passed as --add-dir), e.g. "~/Documents/School". */
	public java.util.List<String> extraDirectories = new java.util.ArrayList<>();
	/** While the laptop is in your offhand, chat messages go to Claude instead of the server. Start a message with ! to send it publicly. */
	public boolean offhandChatToClaude = true;
	/** Model alias or id passed to --model. Empty means your Claude Code default. */
	public String model = "";
	/** Claude Code permission mode: manual, acceptEdits, plan, auto, ... */
	public String permissionMode = "manual";
	/** Also show Claude's replies in your chat (only you can see them). Off by default; turn on with /claudecraft echo on. */
	public boolean echoRepliesToChat = false;
	/** Banner (toast) when Claude finishes, needs you or hits a problem. Turn off with /claudecraft toasts off. */
	public boolean toasts = true;
	/** Sound when Claude finishes, needs you or hits a problem. Turn off with /claudecraft sounds off. */
	public boolean sounds = true;
	/** How see-through the offhand mini screen's background is, 0 (invisible) to 100 (solid). Text always stays solid. */
	public int offhandOpacity = 90;
	/** Let K and /claude open Claude anywhere, even without a laptop. Off by default: you need a laptop in your inventory or offhand, or a placed one. */
	public boolean accessAnywhere = false;
	/** Hold the voice key (V) to talk to Claude. The speech model downloads the first time, after you agree. */
	public boolean voiceInput = true;
	/** The laptop's tabs, each a Claude Code session resumed after a game restart. */
	public java.util.List<SavedTab> tabs = new java.util.ArrayList<>();
	/** Which tab was selected. */
	public int activeTab = 0;
	/** Old single-conversation setting (before tabs). Moved into {@link #tabs} on first load. */
	public String lastSessionId = "";

	public static final class SavedTab {
		public String sessionId = "";
		public String title = "";

		public SavedTab() {
		}

		public SavedTab(String sessionId, String title) {
			this.sessionId = sessionId;
			this.title = title;
		}
	}

	public static ClaudeConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	private static ClaudeConfig load() {
		if (Files.exists(FILE)) {
			try {
				ClaudeConfig cfg = GSON.fromJson(Files.readString(FILE), ClaudeConfig.class);
				if (cfg != null) {
					return cfg;
				}
			} catch (Exception e) {
				ClaudeCraft.LOGGER.warn("Could not read {}, using defaults", FILE, e);
			}
		}
		ClaudeConfig cfg = new ClaudeConfig();
		cfg.save();
		return cfg;
	}

	public void save() {
		try {
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, GSON.toJson(this));
		} catch (IOException e) {
			ClaudeCraft.LOGGER.warn("Could not save {}", FILE, e);
		}
	}

	public Path resolvedWorkingDirectory() {
		if (workingDirectory != null && !workingDirectory.isBlank()) {
			return expand(workingDirectory);
		}
		return FabricLoader.getInstance().getGameDir().resolve("claudecraft-workspace");
	}

	public java.util.List<Path> resolvedExtraDirectories() {
		java.util.List<Path> out = new java.util.ArrayList<>();
		if (extraDirectories != null) {
			for (String d : extraDirectories) {
				if (d != null && !d.isBlank()) {
					out.add(expand(d));
				}
			}
		}
		return out;
	}

	/** Turns "~/Documents" into an absolute path. */
	public static Path expand(String path) {
		String p = path.strip();
		if (p.equals("~") || p.startsWith("~/")) {
			p = System.getProperty("user.home") + p.substring(1);
		}
		return Path.of(p).toAbsolutePath().normalize();
	}
}
