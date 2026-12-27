package com.itzbroxxz.autobrewer;

import net.minecraft.item.Item;
import net.minecraft.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class CraftingRecipeRegistry {
	// Grid uses 9 entries (indices 0..8 representing 3x3 crafting grid row-by-row; null = empty)
	public record CraftRecipe(
			String id,
			String displayName,
			Item outputItem,
			Item[] grid,
			boolean upgradeToNetherite,
			Item baseDiamondItem
	) {
		public Map<Item, Integer> getIngredientCounts() {
			Map<Item, Integer> counts = new HashMap<>();
			for (Item item : grid) {
				if (item != null) {
					counts.merge(item, 1, Integer::sum);
				}
			}
			return counts;
		}
	}

	private static Item[] grid(Item... items) {
		Item[] arr = new Item[9];
		for (int i = 0; i < Math.min(9, items.length); i++) {
			arr[i] = items[i];
		}
		return arr;
	}

	public static final List<CraftRecipe> ALL_RECIPES = List.of(
			// Diamond Armor
			new CraftRecipe("diamond_helmet", "Diamond Helmet", Items.DIAMOND_HELMET, grid(
					Items.DIAMOND, Items.DIAMOND, Items.DIAMOND,
					Items.DIAMOND, null, Items.DIAMOND,
					null, null, null
			), false, null),
			new CraftRecipe("diamond_chestplate", "Diamond Chestplate", Items.DIAMOND_CHESTPLATE, grid(
					Items.DIAMOND, null, Items.DIAMOND,
					Items.DIAMOND, Items.DIAMOND, Items.DIAMOND,
					Items.DIAMOND, Items.DIAMOND, Items.DIAMOND
			), false, null),
			new CraftRecipe("diamond_leggings", "Diamond Leggings", Items.DIAMOND_LEGGINGS, grid(
					Items.DIAMOND, Items.DIAMOND, Items.DIAMOND,
					Items.DIAMOND, null, Items.DIAMOND,
					Items.DIAMOND, null, Items.DIAMOND
			), false, null),
			new CraftRecipe("diamond_boots", "Diamond Boots", Items.DIAMOND_BOOTS, grid(
					null, null, null,
					Items.DIAMOND, null, Items.DIAMOND,
					Items.DIAMOND, null, Items.DIAMOND
			), false, null),

			// Diamond Weapons & Tools
			new CraftRecipe("diamond_sword", "Diamond Sword", Items.DIAMOND_SWORD, grid(
					null, Items.DIAMOND, null,
					null, Items.DIAMOND, null,
					null, Items.STICK, null
			), false, null),
			new CraftRecipe("diamond_axe", "Diamond Axe", Items.DIAMOND_AXE, grid(
					Items.DIAMOND, Items.DIAMOND, null,
					Items.DIAMOND, Items.STICK, null,
					null, Items.STICK, null
			), false, null),
			new CraftRecipe("diamond_pickaxe", "Diamond Pickaxe", Items.DIAMOND_PICKAXE, grid(
					Items.DIAMOND, Items.DIAMOND, Items.DIAMOND,
					null, Items.STICK, null,
					null, Items.STICK, null
			), false, null),

			// Iron Armor
			new CraftRecipe("iron_helmet", "Iron Helmet", Items.IRON_HELMET, grid(
					Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT,
					Items.IRON_INGOT, null, Items.IRON_INGOT,
					null, null, null
			), false, null),
			new CraftRecipe("iron_chestplate", "Iron Chestplate", Items.IRON_CHESTPLATE, grid(
					Items.IRON_INGOT, null, Items.IRON_INGOT,
					Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT,
					Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT
			), false, null),
			new CraftRecipe("iron_leggings", "Iron Leggings", Items.IRON_LEGGINGS, grid(
					Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT,
					Items.IRON_INGOT, null, Items.IRON_INGOT,
					Items.IRON_INGOT, null, Items.IRON_INGOT
			), false, null),
			new CraftRecipe("iron_boots", "Iron Boots", Items.IRON_BOOTS, grid(
					null, null, null,
					Items.IRON_INGOT, null, Items.IRON_INGOT,
					Items.IRON_INGOT, null, Items.IRON_INGOT
			), false, null),

			// Iron Sword & Utility
			new CraftRecipe("iron_sword", "Iron Sword", Items.IRON_SWORD, grid(
					null, Items.IRON_INGOT, null,
					null, Items.IRON_INGOT, null,
					null, Items.STICK, null
			), false, null),
			new CraftRecipe("shield", "Shield", Items.SHIELD, grid(
					Items.OAK_PLANKS, Items.IRON_INGOT, Items.OAK_PLANKS,
					Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS,
					null, Items.OAK_PLANKS, null
			), false, null),
			new CraftRecipe("golden_apple", "Golden Apple", Items.GOLDEN_APPLE, grid(
					Items.GOLD_INGOT, Items.GOLD_INGOT, Items.GOLD_INGOT,
					Items.GOLD_INGOT, Items.APPLE, Items.GOLD_INGOT,
					Items.GOLD_INGOT, Items.GOLD_INGOT, Items.GOLD_INGOT
			), false, null),

			// Netherite Upgrade Helpers (Smithing Table)
			new CraftRecipe("netherite_helmet", "Netherite Helmet", Items.NETHERITE_HELMET, grid(), true, Items.DIAMOND_HELMET),
			new CraftRecipe("netherite_chestplate", "Netherite Chestplate", Items.NETHERITE_CHESTPLATE, grid(), true, Items.DIAMOND_CHESTPLATE),
			new CraftRecipe("netherite_leggings", "Netherite Leggings", Items.NETHERITE_LEGGINGS, grid(), true, Items.DIAMOND_LEGGINGS),
			new CraftRecipe("netherite_boots", "Netherite Boots", Items.NETHERITE_BOOTS, grid(), true, Items.DIAMOND_BOOTS),
			new CraftRecipe("netherite_sword", "Netherite Sword", Items.NETHERITE_SWORD, grid(), true, Items.DIAMOND_SWORD),
			new CraftRecipe("netherite_axe", "Netherite Axe", Items.NETHERITE_AXE, grid(), true, Items.DIAMOND_AXE),
			new CraftRecipe("netherite_pickaxe", "Netherite Pickaxe", Items.NETHERITE_PICKAXE, grid(), true, Items.DIAMOND_PICKAXE)
	);

	public static CraftRecipe findById(String id) {
		if (id == null) return null;
		String norm = id.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
		for (CraftRecipe r : ALL_RECIPES) {
			if (r.id().equals(norm)) {
				return r;
			}
		}
		return null;
	}
}
