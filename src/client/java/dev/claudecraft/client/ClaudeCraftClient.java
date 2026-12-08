package dev.claudecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.claudecraft.ClaudeCraft;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public class ClaudeCraftClient implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(ClaudeCraft.id("main"));
	private static KeyMapping openKey;
	private static KeyMapping scrollKey;
	private static boolean openNextTick;
	private static boolean sendingPublicly;

	@Override
	public void onInitializeClient() {
		ClaudeConfig.get();
		ClaudeCraft.openLaptopHook = () -> openNextTick = true;

		openKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.claudecraft.open_laptop", InputConstants.KEY_K, CATEGORY));
		// Held with the mouse wheel to scroll the offhand mini screen (see MouseHandlerMixin). Vanilla doesn't use Left Alt.
		scrollKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.claudecraft.scroll_offhand", InputConstants.KEY_LALT, CATEGORY));
		// Hold to talk to Claude. V, because F swaps your offhand (where the laptop goes).
		VoiceInput.register(CATEGORY);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			VoiceInput.tick(mc);
			while (openKey.consumeClick()) {
				if (canAccessWithoutPlacedLaptop()) {
					openNextTick = true;
				} else {
					sayNeedLaptop();
				}
			}
			if (openNextTick) {
				openNextTick = false;
				if (!(mc.gui.screen() instanceof LaptopScreen)) {
					mc.gui.setScreen(new LaptopScreen());
				}
			}
		});

		HudElementRegistry.addLast(ClaudeCraft.id("status"), StatusHud::extract);

		// With the laptop in your offhand, normal chat goes to Claude and never reaches the server.
		// Start a message with "!" to send it to the server's public chat instead.
		ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
			if (sendingPublicly || !ClaudeConfig.get().offhandChatToClaude || !isLaptopInOffhand()) {
				return true;
			}
			Minecraft mc = Minecraft.getInstance();
			if (message.startsWith("!")) {
				String publicMessage = message.substring(1).strip();
				if (!publicMessage.isEmpty()) {
					sendingPublicly = true;
					try {
						mc.player.connection.sendChat(publicMessage);
					} finally {
						sendingPublicly = false;
					}
				}
				return false;
			}
			// Nothing is added to chat; the conversation shows on the offhand mini screen.
			sendFromPlayer(message);
			return false;
		});

		// Client commands run on your machine only; they are never sent to the server.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
			dispatcher.register(ClientCommands.literal("claude")
					.executes(ctx -> {
						if (!canAccessWithoutPlacedLaptop()) {
							ctx.getSource().sendError(Component.literal(NEED_LAPTOP));
							return 0;
						}
						openNextTick = true;
						return 1;
					})
					.then(ClientCommands.argument("message", StringArgumentType.greedyString())
							.executes(ctx -> {
								if (!canAccessWithoutPlacedLaptop()) {
									ctx.getSource().sendError(Component.literal(NEED_LAPTOP));
									return 0;
								}
								String msg = StringArgumentType.getString(ctx, "message");
								ClaudeSession.get().send(msg);
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r sent. You'll get a notification when it's done."));
								return 1;
							})));

			dispatcher.register(ClientCommands.literal("claudecraft")
					.executes(ctx -> showHelp(ctx.getSource()))
					.then(ClientCommands.literal("help").executes(ctx -> showHelp(ctx.getSource())))
					.then(ClientCommands.literal("new").executes(ctx -> {
						if (!ClaudeTabs.newTab()) {
							ctx.getSource().sendError(Component.literal("You already have " + ClaudeTabs.MAX_TABS + " tabs. Close one on the laptop first."));
							return 0;
						}
						ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r opened a new tab. Your other conversations are still on the laptop."));
						return 1;
					}))
					.then(ClientCommands.literal("allow").executes(ctx -> {
						if (ClaudeSession.get().pendingPermission() == null) {
							ctx.getSource().sendError(Component.literal("Claude isn't waiting for permission."));
							return 0;
						}
						ClaudeSession.get().answerPermission(true);
						ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r allowed."));
						return 1;
					}))
					.then(ClientCommands.literal("deny").executes(ctx -> {
						if (ClaudeSession.get().pendingPermission() == null) {
							ctx.getSource().sendError(Component.literal("Claude isn't waiting for permission."));
							return 0;
						}
						ClaudeSession.get().answerPermission(false);
						ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r denied."));
						return 1;
					}))
					.then(ClientCommands.literal("stop").executes(ctx -> {
						ClaudeSession.get().interrupt();
						return 1;
					}))
					.then(ClientCommands.literal("dir").then(ClientCommands.argument("path", StringArgumentType.greedyString())
							.executes(ctx -> {
								ClaudeConfig cfg = ClaudeConfig.get();
								cfg.workingDirectory = StringArgumentType.getString(ctx, "path").strip();
								cfg.save();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r now works in " + cfg.resolvedWorkingDirectory()
										+ (ClaudeTabs.newTab() ? " (in a new tab)." : ". Close a tab on the laptop to start one there.")));
								return 1;
							})))
					.then(ClientCommands.literal("adddir").then(ClientCommands.argument("path", StringArgumentType.greedyString())
							.executes(ctx -> {
								java.nio.file.Path path = ClaudeConfig.expand(StringArgumentType.getString(ctx, "path"));
								if (!java.nio.file.Files.isDirectory(path)) {
									ctx.getSource().sendError(Component.literal("Folder not found: " + path));
									return 0;
								}
								ClaudeConfig cfg = ClaudeConfig.get();
								if (!cfg.resolvedExtraDirectories().contains(path)) {
									cfg.extraDirectories.add(path.toString());
									cfg.save();
								}
								ClaudeTabs.reloadSettingsKeepingConversations();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r can now also work in " + path));
								return 1;
							})))
					.then(ClientCommands.literal("removedir").then(ClientCommands.argument("path", StringArgumentType.greedyString())
							.executes(ctx -> {
								java.nio.file.Path path = ClaudeConfig.expand(StringArgumentType.getString(ctx, "path"));
								ClaudeConfig cfg = ClaudeConfig.get();
								boolean removed = cfg.extraDirectories.removeIf(d -> ClaudeConfig.expand(d).equals(path));
								cfg.save();
								ClaudeTabs.reloadSettingsKeepingConversations();
								ctx.getSource().sendFeedback(Component.literal(removed
										? "§6[Claude]§r removed " + path
										: "§6[Claude]§r that folder wasn't in the list."));
								return 1;
							})))
					.then(ClientCommands.literal("key")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r the laptop open/close key is "
										+ openKeyName() + ". Change it with /claudecraft key <key>, e.g. /claudecraft key j"));
								return 1;
							})
							.then(ClientCommands.argument("key", StringArgumentType.greedyString())
									.suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(KEY_SUGGESTIONS, builder))
									.executes(ctx -> rebindOpenKey(ctx.getSource(), StringArgumentType.getString(ctx, "key")))))
					.then(ClientCommands.literal("voicekey")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r hold " + VoiceInput.keyName()
										+ " to talk to Claude. Change it with /claudecraft voicekey <key>, e.g. /claudecraft voicekey b"));
								return 1;
							})
							.then(ClientCommands.argument("key", StringArgumentType.greedyString())
									.suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(KEY_SUGGESTIONS, builder))
									.executes(ctx -> rebind(ctx.getSource(), VoiceInput.key(), "talk-to-Claude key", "Hold %s to talk to Claude.",
											StringArgumentType.getString(ctx, "key")))))
					.then(ClientCommands.literal("voice")
							.executes(ctx -> {
								ClaudeConfig cfg = ClaudeConfig.get();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r voice input is " + (cfg.voiceInput ? "on" : "off")
										+ ". Hold " + VoiceInput.keyName() + " to talk. "
										+ (VoiceInput.isModelDownloaded() ? "The speech model is downloaded." : "The speech model downloads the first time you use it.")
										+ " Use /claudecraft voice on|off|remove."));
								return 1;
							})
							.then(ClientCommands.literal("on").executes(ctx -> setVoice(ctx.getSource(), true)))
							.then(ClientCommands.literal("off").executes(ctx -> setVoice(ctx.getSource(), false)))
							.then(ClientCommands.literal("remove").executes(ctx -> {
								if (VoiceInput.state() != VoiceInput.State.IDLE) {
									ctx.getSource().sendError(Component.literal("Voice input is busy. Try again in a moment."));
									return 0;
								}
								try {
									ctx.getSource().sendFeedback(Component.literal(VoiceInput.removeModel()
											? "§6[Claude]§r deleted the speech model. It downloads again if you use voice input."
											: "§6[Claude]§r the speech model isn't downloaded."));
									return 1;
								} catch (java.io.IOException e) {
									ctx.getSource().sendError(Component.literal("Couldn't delete the speech model: " + e.getMessage()));
									return 0;
								}
							})))
					.then(ClientCommands.literal("echo")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r chat echo is "
										+ (ClaudeConfig.get().echoRepliesToChat ? "on" : "off") + ". Use /claudecraft echo on|off."));
								return 1;
							})
							.then(ClientCommands.literal("on").executes(ctx -> setEcho(ctx.getSource(), true)))
							.then(ClientCommands.literal("off").executes(ctx -> setEcho(ctx.getSource(), false))))
					.then(ClientCommands.literal("opacity")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r the offhand screen is "
										+ ClaudeConfig.get().offhandOpacity + "% opaque. Change it with /claudecraft opacity <0-100>."));
								return 1;
							})
							.then(ClientCommands.argument("percent", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
									.executes(ctx -> {
										ClaudeConfig cfg = ClaudeConfig.get();
										cfg.offhandOpacity = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "percent");
										cfg.save();
										ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r offhand screen background set to "
												+ cfg.offhandOpacity + "% opaque" + (cfg.offhandOpacity == 0 ? " (text only)." : ".")));
										return 1;
									})))
					.then(ClientCommands.literal("toasts")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r banner notifications are "
										+ (ClaudeConfig.get().toasts ? "on" : "off") + ". Use /claudecraft toasts on|off."));
								return 1;
							})
							.then(ClientCommands.literal("on").executes(ctx -> setToasts(ctx.getSource(), true)))
							.then(ClientCommands.literal("off").executes(ctx -> setToasts(ctx.getSource(), false))))
					.then(ClientCommands.literal("sounds")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r notification sounds are "
										+ (ClaudeConfig.get().sounds ? "on" : "off") + ". Use /claudecraft sounds on|off."));
								return 1;
							})
							.then(ClientCommands.literal("on").executes(ctx -> setSounds(ctx.getSource(), true)))
							.then(ClientCommands.literal("off").executes(ctx -> setSounds(ctx.getSource(), false))))
					.then(ClientCommands.literal("anywhere")
							.executes(ctx -> {
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r access anywhere is "
										+ (ClaudeConfig.get().accessAnywhere ? "on" : "off") + ". Use /claudecraft anywhere on|off."));
								return 1;
							})
							.then(ClientCommands.literal("on").executes(ctx -> setAnywhere(ctx.getSource(), true)))
							.then(ClientCommands.literal("off").executes(ctx -> setAnywhere(ctx.getSource(), false))))
					.then(ClientCommands.literal("dirs").executes(ctx -> {
						ClaudeConfig cfg = ClaudeConfig.get();
						ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r main folder: " + cfg.resolvedWorkingDirectory()));
						for (java.nio.file.Path p : cfg.resolvedExtraDirectories()) {
							ctx.getSource().sendFeedback(Component.literal("  also: " + p));
						}
						return 1;
					}))
					.then(ClientCommands.literal("model").then(ClientCommands.argument("name", StringArgumentType.word())
							.executes(ctx -> {
								ClaudeConfig cfg = ClaudeConfig.get();
								cfg.model = StringArgumentType.getString(ctx, "name");
								cfg.save();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r model set to " + cfg.model
										+ (ClaudeTabs.newTab() ? " (in a new tab)." : ". Close a tab on the laptop to start one with it.")));
								return 1;
							}))));
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
			VoiceInput.shutdown();
			ClaudeTabs.shutdownAll();
		});
	}

	/**
	 * A message typed in offhand chat or spoken with the voice key. While Claude is asking for permission,
	 * "yes"/"no" (and similar) answer it; anything else goes to Claude.
	 */
	static void sendFromPlayer(String message) {
		ClaudeSession session = ClaudeSession.get();
		if (session.pendingPermission() != null) {
			// Spoken answers come back as "Yes." so punctuation is ignored.
			String answer = message.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("\\p{Punct}", "").strip();
			if (java.util.Set.of("y", "yes", "allow", "ok", "okay", "sure").contains(answer)) {
				session.answerPermission(true);
				return;
			}
			if (java.util.Set.of("n", "no", "deny", "nope").contains(answer)) {
				session.answerPermission(false);
				return;
			}
		}
		session.send(message);
	}

	/** Command, what it does. Shown by /claudecraft help. */
	private static final String[][] HELP = {
			{"/claude", "open the laptop"},
			{"/claude <message>", "send Claude a message"},
			{"/claudecraft new", "open a new tab (other tabs are kept)"},
			{"/claudecraft stop", "stop what Claude is doing"},
			{"/claudecraft allow", "allow Claude's permission request"},
			{"/claudecraft deny", "deny Claude's permission request"},
			{"/claudecraft dir <path>", "change Claude's main folder (opens a new tab)"},
			{"/claudecraft adddir <path>", "let Claude use another folder too"},
			{"/claudecraft removedir <path>", "take a folder away from Claude"},
			{"/claudecraft dirs", "list the folders Claude can use"},
			{"/claudecraft model <name>", "switch model, e.g. opus, sonnet (opens a new tab)"},
			{"/claudecraft key [key]", "show or change the laptop open/close key"},
			{"/claudecraft voice [on|off|remove]", "turn hold-to-talk on or off, or delete the speech model"},
			{"/claudecraft voicekey [key]", "show or change the hold-to-talk key"},
			{"/claudecraft echo [on|off]", "show Claude's replies in your chat too"},
			{"/claudecraft opacity [0-100]", "how see-through the offhand screen is"},
			{"/claudecraft toasts [on|off]", "show or hide the banner when Claude is done or needs you"},
			{"/claudecraft sounds [on|off]", "turn the notification sounds on or off"},
			{"/claudecraft anywhere [on|off]", "open Claude with the key or /claude without a laptop"},
			{"/claudecraft help", "show this list"},
	};

	private static int showHelp(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source) {
		source.sendFeedback(Component.literal("§6--- ClaudeCraft commands ---"));
		for (String[] row : HELP) {
			// Clicking a command puts it in your chat box, ready to finish and send.
			String suggestion = row[0].replaceAll(" [<\\[].*$", " ");
			source.sendFeedback(Component.literal(row[0]).withStyle(style -> style
							.withColor(net.minecraft.ChatFormatting.YELLOW)
							.withClickEvent(new net.minecraft.network.chat.ClickEvent.SuggestCommand(suggestion))
							.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(Component.literal("Click to type it"))))
					.append(Component.literal(" - " + row[1]).withStyle(net.minecraft.ChatFormatting.GRAY)));
		}
		source.sendFeedback(Component.literal("§7Laptop in offhand: chat goes to Claude, §f!message§7 goes to public chat, §fyes§7/§fno§7 answers permission requests. "
				+ openKeyName() + " opens and closes the laptop. Hold " + VoiceInput.keyName() + " to talk to Claude."));
		return 1;
	}

	private static final java.util.List<String> KEY_SUGGESTIONS = buildKeySuggestions();

	private static java.util.List<String> buildKeySuggestions() {
		java.util.List<String> keys = new java.util.ArrayList<>();
		for (char c = 'a'; c <= 'z'; c++) {
			keys.add(String.valueOf(c));
		}
		for (char c = '0'; c <= '9'; c++) {
			keys.add(String.valueOf(c));
		}
		for (int i = 1; i <= 12; i++) {
			keys.add("f" + i);
		}
		keys.addAll(java.util.List.of("grave.accent", "minus", "equal", "left.bracket", "right.bracket", "backslash",
				"semicolon", "apostrophe", "comma", "period", "slash", "tab", "caps.lock", "left.alt", "right.alt",
				"right.shift", "right.control", "insert", "delete", "home", "end", "page.up", "page.down",
				"keypad.0", "keypad.1", "keypad.2", "keypad.3", "keypad.4", "keypad.5", "keypad.6", "keypad.7",
				"keypad.8", "keypad.9", "mouse.4", "mouse.5"));
		return keys;
	}

	/** Turns what you typed ("j", "F6", "page up", "mouse 4") into a Minecraft key. Returns null if unknown. */
	private static InputConstants.Key parseKey(String typed) {
		String name = typed.strip().toLowerCase(java.util.Locale.ROOT).replace(' ', '.').replace('_', '.');
		if (name.isEmpty()) {
			return null;
		}
		if (!name.startsWith("key.")) {
			name = name.startsWith("mouse.") ? "key." + name : "key.keyboard." + name;
		}
		try {
			InputConstants.Key key = InputConstants.getKey(name);
			if (key == null || key.equals(InputConstants.UNKNOWN) || key.getValue() == -1) {
				return null;
			}
			return key;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static int rebindOpenKey(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, String typed) {
		return rebind(source, openKey, "laptop key", "The laptop now opens and closes with %s.", typed);
	}

	/** Rebinds one of our keys, refusing Esc and keys another binding already uses. */
	private static int rebind(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, KeyMapping mapping,
			String what, String done, String typed) {
		InputConstants.Key key = parseKey(typed);
		if (key == null) {
			source.sendError(Component.literal("\"" + typed + "\" isn't a key I recognise. Try a letter like j, a number, or f6."));
			return 0;
		}
		if (key.getName().equals("key.keyboard.escape")) {
			source.sendError(Component.literal("Esc is reserved for menus. Try a different key."));
			return 0;
		}
		if (mapping.matches(key)) {
			source.sendFeedback(Component.literal("§6[Claude]§r " + key.getDisplayName().getString() + " is already the " + what + "."));
			return 1;
		}
		Minecraft mc = Minecraft.getInstance();
		for (KeyMapping other : mc.options.keyMappings) {
			if (other != mapping && !other.isUnbound() && other.matches(key)) {
				source.sendError(Component.literal(key.getDisplayName().getString() + " is already bound to \""
						+ Component.translatable(other.getName()).getString() + "\" ("
						+ other.getCategory().label().getString() + "). Try a different key."));
				return 0;
			}
		}
		mapping.setKey(key);
		KeyMapping.resetMapping();
		mc.options.save();
		source.sendFeedback(Component.literal("§6[Claude]§r " + String.format(done, key.getDisplayName().getString())));
		return 1;
	}

	public static KeyMapping openKey() {
		return openKey;
	}

	private static int setEcho(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.echoRepliesToChat = on;
		cfg.save();
		source.sendFeedback(Component.literal(on
				? "§6[Claude]§r replies will also show in your chat (only you can see them)."
				: "§6[Claude]§r replies will only show on the laptop."));
		return 1;
	}

	private static final String NEED_LAPTOP =
			"You need a laptop in your inventory, or right-click a placed one. Use /claudecraft anywhere on to open Claude without one.";

	/** Key and /claude: allowed with "anywhere" on, or with a laptop in the inventory or offhand. Placed laptops always work. */
	static boolean canAccessWithoutPlacedLaptop() {
		return ClaudeConfig.get().accessAnywhere || hasLaptop();
	}

	/** True when a laptop is in the player's inventory or offhand. */
	public static boolean hasLaptop() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return false;
		}
		return isLaptopInOffhand()
				|| mc.player.getInventory().contains(stack -> stack.getItem() == ClaudeCraft.LAPTOP_ITEM);
	}

	private static void sayNeedLaptop() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			// Kept short so it fits above the hotbar; the full hint is in /claude's chat error.
			mc.player.sendOverlayMessage(Component.literal("You need a laptop to open Claude"));
		}
	}

	private static int setVoice(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.voiceInput = on;
		cfg.save();
		source.sendFeedback(Component.literal(on
				? "§6[Claude]§r hold " + VoiceInput.keyName() + " to talk to Claude."
				: "§6[Claude]§r voice input is off. " + VoiceInput.keyName() + " does nothing now."));
		return 1;
	}

	private static int setToasts(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.toasts = on;
		cfg.save();
		source.sendFeedback(Component.literal(on
				? "§6[Claude]§r banners will show when Claude is done or needs you."
				: "§6[Claude]§r no more banners. The status light in the top-left still shows what Claude is doing."));
		return 1;
	}

	private static int setSounds(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.sounds = on;
		cfg.save();
		source.sendFeedback(Component.literal(on
				? "§6[Claude]§r sounds will play when Claude is done or needs you."
				: "§6[Claude]§r no more notification sounds."));
		return 1;
	}

	private static int setAnywhere(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
		ClaudeConfig cfg = ClaudeConfig.get();
		cfg.accessAnywhere = on;
		cfg.save();
		source.sendFeedback(Component.literal(on
				? "§6[Claude]§r " + openKeyName() + " and /claude now open Claude anywhere, no laptop needed."
				: "§6[Claude]§r you now need a laptop in your inventory or offhand, or a placed one, to open Claude."));
		return 1;
	}

	/** True while the offhand scroll key is held. Reads the key directly so it also works with chat open. */
	public static boolean isScrollKeyHeld() {
		if (scrollKey == null || scrollKey.isUnbound()) {
			return false;
		}
		InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(scrollKey);
		if (key.getType() == InputConstants.Type.KEYBOARD) {
			return InputConstants.isKeyDown(key.getValue());
		}
		return scrollKey.isDown();
	}

	public static String scrollKeyName() {
		return scrollKey == null ? "Left Alt" : scrollKey.getTranslatedKeyMessage().getString();
	}

	public static boolean isLaptopInOffhand() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null && mc.player.getOffhandItem().getItem() == ClaudeCraft.LAPTOP_ITEM;
	}

	public static String openKeyName() {
		return openKey == null ? "K" : openKey.getTranslatedKeyMessage().getString();
	}

	static Minecraft mc() {
		return Minecraft.getInstance();
	}
}
