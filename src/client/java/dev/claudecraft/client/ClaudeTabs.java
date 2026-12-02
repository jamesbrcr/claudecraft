package dev.claudecraft.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The laptop's tabs. Each tab is its own Claude conversation ({@link ClaudeSession}) with its own
 * Claude Code process, so a tab keeps working while you look at another. Tabs are saved in the
 * config and resumed after a game restart. There is always at least one tab.
 */
public final class ClaudeTabs {
	public static final int MAX_TABS = 8;

	private static final List<ClaudeSession> TABS = new ArrayList<>();
	private static int active;

	private ClaudeTabs() {
	}

	public static synchronized List<ClaudeSession> all() {
		ensureLoaded();
		return List.copyOf(TABS);
	}

	public static synchronized ClaudeSession active() {
		ensureLoaded();
		return TABS.get(active);
	}

	public static synchronized int activeIndex() {
		ensureLoaded();
		return active;
	}

	public static synchronized void select(int index) {
		ensureLoaded();
		if (index >= 0 && index < TABS.size() && index != active) {
			active = index;
			save();
		}
	}

	/** Opens a new empty tab and selects it. Returns false if there are already {@link #MAX_TABS}. */
	public static synchronized boolean newTab() {
		ensureLoaded();
		if (TABS.size() >= MAX_TABS) {
			return false;
		}
		ClaudeSession tab = new ClaudeSession("", "");
		tab.info("New conversation. Claude works in " + ClaudeConfig.get().resolvedWorkingDirectory());
		TABS.add(tab);
		active = TABS.size() - 1;
		save();
		return true;
	}

	/** Closes a tab for good: stops its Claude Code process and forgets the conversation. */
	public static synchronized void close(int index) {
		ensureLoaded();
		if (index < 0 || index >= TABS.size()) {
			return;
		}
		TABS.remove(index).shutdown();
		if (TABS.isEmpty()) {
			TABS.add(new ClaudeSession("", ""));
		}
		if (active > index || active >= TABS.size()) {
			active = Math.max(0, active - 1);
		}
		save();
	}

	/** Restarts every tab's Claude Code with new settings (like extra folders) on its next message, keeping the conversations. */
	public static synchronized void reloadSettingsKeepingConversations() {
		ensureLoaded();
		for (ClaudeSession tab : TABS) {
			tab.reloadSettingsKeepingConversation();
		}
	}

	public static synchronized void shutdownAll() {
		for (ClaudeSession tab : TABS) {
			tab.shutdown();
		}
	}

	static synchronized void save() {
		if (TABS.isEmpty()) {
			return; // Still loading.
		}
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.tabs = new ArrayList<>();
		for (ClaudeSession tab : TABS) {
			cfg.tabs.add(new ClaudeConfig.SavedTab(tab.sessionId(), tab.title()));
		}
		cfg.activeTab = active;
		cfg.save();
	}

	private static void ensureLoaded() {
		if (!TABS.isEmpty()) {
			return;
		}
		ClaudeConfig cfg = ClaudeConfig.get();
		if (cfg.tabs != null) {
			for (ClaudeConfig.SavedTab saved : cfg.tabs) {
				if (saved != null) {
					TABS.add(new ClaudeSession(saved.sessionId, saved.title));
				}
			}
		}
		if (TABS.isEmpty()) {
			// First run, or a config from before tabs: carry the old conversation over.
			TABS.add(new ClaudeSession(cfg.lastSessionId, ""));
		}
		cfg.lastSessionId = "";
		active = Math.max(0, Math.min(cfg.activeTab, TABS.size() - 1));
		save();
	}
}
