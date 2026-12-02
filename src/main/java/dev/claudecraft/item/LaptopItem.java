package dev.claudecraft.item;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;

/**
 * The laptop item. Right-click on a block to place it; right-clicking the air does nothing.
 * Holding it in the offhand shows a small screen on the HUD.
 */
public class LaptopItem extends BlockItem {
	public LaptopItem(Block block, Properties properties) {
		super(block, properties);
	}
}
