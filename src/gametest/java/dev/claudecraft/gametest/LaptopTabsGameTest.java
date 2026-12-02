package dev.claudecraft.gametest;

import dev.claudecraft.client.ClaudeTabs;
import dev.claudecraft.client.LaptopScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Clicks the laptop's tabs with the real mouse: switching tabs and closing one with its ×. */
public class LaptopTabsGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// On the title screen.
		context.setScreen(LaptopScreen::new);
		context.waitForScreen(LaptopScreen.class);
		clickThroughTabs(context, "title");
		context.setScreen(net.minecraft.client.gui.screens.TitleScreen::new);

		// In a world, opened with the K key like a player would.
		try (var world = context.worldBuilder().create()) {
			context.runOnClient(mc -> dev.claudecraft.client.ClaudeConfig.get().accessAnywhere = true);
			context.waitTicks(20);
			context.getInput().pressKey(dev.claudecraft.client.ClaudeCraftClient.openKey());
			context.waitForScreen(LaptopScreen.class);
			clickThroughTabs(context, "world");
			context.setScreen(() -> null);
		}
	}

	private static void clickThroughTabs(ClientGameTestContext context, String where) {
		context.runOnClient(mc -> {
			while (ClaudeTabs.all().size() > 1) {
				ClaudeTabs.close(0);
			}
			while (ClaudeTabs.all().size() < ClaudeTabs.MAX_TABS) {
				ClaudeTabs.newTab();
			}
		});
		context.waitTicks(2);
		int last = ClaudeTabs.MAX_TABS - 1;
		check(context.computeOnClient(mc -> ClaudeTabs.activeIndex()) == last, "the newest tab should be selected");
		context.takeScreenshot("laptop-tabs-before-" + where);

		clickTab(context, 3, false);
		check(context.computeOnClient(mc -> ClaudeTabs.activeIndex()) == 3, where + ": clicking the fourth tab should select it, but tab "
				+ context.computeOnClient(mc -> ClaudeTabs.activeIndex()) + " is selected");

		clickTab(context, 5, true);
		check(context.computeOnClient(mc -> ClaudeTabs.all().size()) == last, where + ": clicking the × on the sixth tab should close it, but there are "
				+ context.computeOnClient(mc -> ClaudeTabs.all().size()) + " tabs");
		context.takeScreenshot("laptop-tabs-after-" + where);
	}

	/** Moves the real cursor onto tab {@code i} (its label, or its ×) and left-clicks. */
	private static void clickTab(ClientGameTestContext context, int i, boolean onClose) {
		double[] pos = context.computeOnClient(mc -> {
			LaptopScreen screen = (LaptopScreen) mc.gui.screen();
			int[] gui = screen.tabClickPoint(i, onClose);
			double scale = (double) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
			return new double[] {gui[0] * scale, gui[1] * scale};
		});
		context.getInput().setCursorPos(pos[0], pos[1]);
		context.waitTick();
		context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT); // Left is 1 in 26.x, not 0.
		context.waitTicks(2);
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}
