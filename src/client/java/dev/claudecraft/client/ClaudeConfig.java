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
	/** Model alias or id passed to --model. Empty means your Claude Code default. */
	public String model = "";
	/** Claude Code permission mode: manual, acceptEdits, plan, auto, ... */
	public String permissionMode = "manual";
	/** Also print Claude's finished replies into your (local only) chat. */
	public boolean echoToChat = true;
	/** Session to resume next time, so a conversation survives game restarts. */
	public String lastSessionId = "";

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
			String dir = workingDirectory.startsWith("~")
					? System.getProperty("user.home") + workingDirectory.substring(1)
					: workingDirectory;
			return Path.of(dir);
		}
		return FabricLoader.getInstance().getGameDir().resolve("claudecraft-workspace");
	}
}
