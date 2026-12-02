package dev.claudecraft.item;

import dev.claudecraft.ClaudeCraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * The laptop item. Right-click on a block to place it; right-click in the air to open the
 * Claude screen without placing it. Holding it in the offhand shows a small screen on the HUD.
 */
public class LaptopItem extends BlockItem {
	public LaptopItem(Block block, Properties properties) {
		super(block, properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide()) {
			ClaudeCraft.openLaptopHook.run();
		}
		return InteractionResult.SUCCESS;
	}
}
