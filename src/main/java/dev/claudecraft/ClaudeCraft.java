package dev.claudecraft;

import dev.claudecraft.block.LaptopBlock;
import dev.claudecraft.item.LaptopItem;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ClaudeCraft implements ModInitializer {
	public static final String MOD_ID = "claudecraft";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static final ResourceKey<Block> LAPTOP_BLOCK_KEY = ResourceKey.create(Registries.BLOCK, id("laptop"));
	public static final ResourceKey<Item> LAPTOP_ITEM_KEY = ResourceKey.create(Registries.ITEM, id("laptop"));

	public static final Block LAPTOP_BLOCK = Registry.register(BuiltInRegistries.BLOCK, LAPTOP_BLOCK_KEY,
			new LaptopBlock(BlockBehaviour.Properties.of()
					.setId(LAPTOP_BLOCK_KEY)
					.strength(1.0f)
					.sound(SoundType.METAL)
					.noOcclusion()
					.lightLevel(state -> 3)));

	public static final Item LAPTOP_ITEM = Registry.register(BuiltInRegistries.ITEM, LAPTOP_ITEM_KEY,
			new LaptopItem(LAPTOP_BLOCK, new Item.Properties()
					.setId(LAPTOP_ITEM_KEY)
					.useBlockDescriptionPrefix()
					.stacksTo(1)));

	/**
	 * Opens the laptop screen. The block and item live in common code, which cannot touch
	 * client classes, so the client entrypoint replaces this with the real implementation.
	 */
	public static Runnable openLaptopHook = () -> { };

	@Override
	public void onInitialize() {
		ResourceKey<CreativeModeTab> functionalBlocks =
				ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks"));
		CreativeModeTabEvents.modifyOutputEvent(functionalBlocks).register(output -> output.accept(LAPTOP_ITEM));
		LOGGER.info("ClaudeCraft loaded");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
