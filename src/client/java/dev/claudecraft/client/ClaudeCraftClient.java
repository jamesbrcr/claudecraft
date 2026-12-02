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
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public class ClaudeCraftClient implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(ClaudeCraft.id("main"));
	private static KeyMapping openKey;
	private static boolean openNextTick;

	@Override
	public void onInitializeClient() {
		ClaudeConfig.get();
		ClaudeCraft.openLaptopHook = () -> openNextTick = true;

		openKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.claudecraft.open_laptop", InputConstants.KEY_K, CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (openKey.consumeClick()) {
				openNextTick = true;
			}
			if (openNextTick) {
				openNextTick = false;
				if (!(mc.gui.screen() instanceof LaptopScreen)) {
					mc.gui.setScreen(new LaptopScreen());
				}
			}
		});

		HudElementRegistry.addLast(ClaudeCraft.id("status"), StatusHud::extract);

		// Client commands run on your machine only; they are never sent to the server.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
			dispatcher.register(ClientCommands.literal("claude")
					.executes(ctx -> {
						openNextTick = true;
						return 1;
					})
					.then(ClientCommands.argument("message", StringArgumentType.greedyString())
							.executes(ctx -> {
								String msg = StringArgumentType.getString(ctx, "message");
								ClaudeSession.get().send(msg);
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r sent. You'll get a notification when it's done."));
								return 1;
							})));

			dispatcher.register(ClientCommands.literal("claudecraft")
					.then(ClientCommands.literal("new").executes(ctx -> {
						ClaudeSession.get().newConversation();
						ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r started a new conversation."));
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
								ClaudeSession.get().newConversation();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r now works in " + cfg.resolvedWorkingDirectory()));
								return 1;
							})))
					.then(ClientCommands.literal("model").then(ClientCommands.argument("name", StringArgumentType.word())
							.executes(ctx -> {
								ClaudeConfig cfg = ClaudeConfig.get();
								cfg.model = StringArgumentType.getString(ctx, "name");
								cfg.save();
								ClaudeSession.get().newConversation();
								ctx.getSource().sendFeedback(Component.literal("§6[Claude]§r model set to " + cfg.model));
								return 1;
							}))));
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> ClaudeSession.get().shutdown());
	}

	public static String openKeyName() {
		return openKey == null ? "K" : openKey.getTranslatedKeyMessage().getString();
	}

	static Minecraft mc() {
		return Minecraft.getInstance();
	}
}
