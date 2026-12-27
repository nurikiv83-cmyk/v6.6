package com.itzbroxxz.autobrewer;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;

import java.util.ArrayList;
import java.util.List;

public class PotionRecipeRegistry {
	public enum Form {
		DRINKABLE("Drinkable", Items.POTION),
		SPLASH("Splash", Items.SPLASH_POTION),
		LINGERING("Lingering", Items.LINGERING_POTION);

		public final String label;
		public final Item bottleItem;

		Form(String label, Item bottleItem) {
			this.label = label;
			this.bottleItem = bottleItem;
		}
	}

	public enum Modifier {
		BASE("Base"),
		EXTENDED("Extended"),
		STRONG("Strong II");

		public final String label;

		Modifier(String label) {
			this.label = label;
		}
	}

	public record BrewStep(Item ingredient, String ingredientName, Item outputBottleItem,
	                       RegistryEntry<Potion> outputPotion, String stageLabel) {
	}

	public record BrewStepTemplate(Item ingredient, String ingredientName,
	                               RegistryEntry<Potion> outputPotion, String stageLabel) {
	}

	public record QueueEntryData(String potionId, Form form, Modifier modifier, int targetCount) {
		public String formatLabel() {
			PotionDef def = getById(potionId);
			Modifier clamped = def.clampModifier(modifier);
			String modStr = clamped == Modifier.BASE ? "" : (clamped == Modifier.STRONG ? " II" : " (Long)");
			String countStr = targetCount > 0 ? targetCount + "x " : "∞ ";
			return countStr + def.displayName() + modStr + " [" + form.label + "]";
		}
	}

	public record KitPreset(String name, String description, List<QueueEntryData> entries) {
	}

	public record PotionDef(
			String id,
			String displayName,
			boolean usesNetherWart,
			List<BrewStepTemplate> baseSteps,
			RegistryEntry<Potion> extendedPotion,
			RegistryEntry<Potion> strongPotion
	) {
		public boolean supportsExtended() {
			return extendedPotion != null;
		}

		public boolean supportsStrong() {
			return strongPotion != null;
		}

		public Modifier clampModifier(Modifier requested) {
			if (requested == Modifier.EXTENDED && !supportsExtended()) {
				return Modifier.BASE;
			}
			if (requested == Modifier.STRONG && !supportsStrong()) {
				return Modifier.BASE;
			}
			return requested;
		}

		public List<BrewStep> buildSteps(Modifier requestedModifier, Form form) {
			Modifier modifier = clampModifier(requestedModifier);
			List<BrewStep> steps = new ArrayList<>();

			for (BrewStepTemplate t : baseSteps) {
				steps.add(new BrewStep(t.ingredient(), t.ingredientName(), Items.POTION, t.outputPotion(), t.stageLabel()));
			}

			RegistryEntry<Potion> currentPotion = baseSteps.get(baseSteps.size() - 1).outputPotion();
			if (modifier == Modifier.EXTENDED && extendedPotion != null) {
				currentPotion = extendedPotion;
				steps.add(new BrewStep(Items.REDSTONE, "Redstone Dust", Items.POTION, currentPotion, displayName + " (Long)"));
			} else if (modifier == Modifier.STRONG && strongPotion != null) {
				currentPotion = strongPotion;
				steps.add(new BrewStep(Items.GLOWSTONE_DUST, "Glowstone Dust", Items.POTION, currentPotion, displayName + " II"));
			}

			if (form == Form.SPLASH || form == Form.LINGERING) {
				steps.add(new BrewStep(Items.GUNPOWDER, "Gunpowder", Items.SPLASH_POTION, currentPotion, "Splash " + displayName));
			}
			if (form == Form.LINGERING) {
				steps.add(new BrewStep(Items.DRAGON_BREATH, "Dragon's Breath", Items.LINGERING_POTION, currentPotion, "Lingering " + displayName));
			}

			return steps;
		}

		public List<Item> getRequiredIngredients(Modifier requestedModifier, Form form) {
			List<Item> list = new ArrayList<>();
			for (BrewStep step : buildSteps(requestedModifier, form)) {
				if (!list.contains(step.ingredient())) {
					list.add(step.ingredient());
				}
			}
			if (!list.contains(Items.BLAZE_POWDER)) {
				list.add(Items.BLAZE_POWDER);
			}
			return list;
		}
	}

	public static final List<PotionDef> ALL_POTIONS = List.of(
			new PotionDef("strength", "Strength", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.BLAZE_POWDER, "Blaze Powder", Potions.STRENGTH, "Strength")
			), Potions.LONG_STRENGTH, Potions.STRONG_STRENGTH),

			new PotionDef("swiftness", "Swiftness", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.SUGAR, "Sugar", Potions.SWIFTNESS, "Swiftness")
			), Potions.LONG_SWIFTNESS, Potions.STRONG_SWIFTNESS),

			new PotionDef("fire_resistance", "Fire Resistance", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.MAGMA_CREAM, "Magma Cream", Potions.FIRE_RESISTANCE, "Fire Resistance")
			), Potions.LONG_FIRE_RESISTANCE, null),

			new PotionDef("healing", "Healing", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.GLISTERING_MELON_SLICE, "Glistering Melon", Potions.HEALING, "Healing")
			), null, Potions.STRONG_HEALING),

			new PotionDef("regeneration", "Regeneration", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.GHAST_TEAR, "Ghast Tear", Potions.REGENERATION, "Regeneration")
			), Potions.LONG_REGENERATION, Potions.STRONG_REGENERATION),

			new PotionDef("night_vision", "Night Vision", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.GOLDEN_CARROT, "Golden Carrot", Potions.NIGHT_VISION, "Night Vision")
			), Potions.LONG_NIGHT_VISION, null),

			new PotionDef("invisibility", "Invisibility", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.GOLDEN_CARROT, "Golden Carrot", Potions.NIGHT_VISION, "Night Vision"),
					new BrewStepTemplate(Items.FERMENTED_SPIDER_EYE, "Fermented Spider Eye", Potions.INVISIBILITY, "Invisibility")
			), Potions.LONG_INVISIBILITY, null),

			new PotionDef("leaping", "Leaping", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.RABBIT_FOOT, "Rabbit's Foot", Potions.LEAPING, "Leaping")
			), Potions.LONG_LEAPING, Potions.STRONG_LEAPING),

			new PotionDef("water_breathing", "Water Breathing", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.PUFFERFISH, "Pufferfish", Potions.WATER_BREATHING, "Water Breathing")
			), Potions.LONG_WATER_BREATHING, null),

			new PotionDef("poison", "Poison", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.SPIDER_EYE, "Spider Eye", Potions.POISON, "Poison")
			), Potions.LONG_POISON, Potions.STRONG_POISON),

			new PotionDef("slowness", "Slowness", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.SUGAR, "Sugar", Potions.SWIFTNESS, "Swiftness"),
					new BrewStepTemplate(Items.FERMENTED_SPIDER_EYE, "Fermented Spider Eye", Potions.SLOWNESS, "Slowness")
			), Potions.LONG_SLOWNESS, Potions.STRONG_SLOWNESS),

			new PotionDef("harming", "Harming", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.GLISTERING_MELON_SLICE, "Glistering Melon", Potions.HEALING, "Healing"),
					new BrewStepTemplate(Items.FERMENTED_SPIDER_EYE, "Fermented Spider Eye", Potions.HARMING, "Harming")
			), null, Potions.STRONG_HARMING),

			new PotionDef("weakness", "Weakness", false, List.of(
					new BrewStepTemplate(Items.FERMENTED_SPIDER_EYE, "Fermented Spider Eye", Potions.WEAKNESS, "Weakness")
			), Potions.LONG_WEAKNESS, null),

			new PotionDef("turtle_master", "Turtle Master", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.TURTLE_HELMET, "Turtle Shell", Potions.TURTLE_MASTER, "Turtle Master")
			), Potions.LONG_TURTLE_MASTER, Potions.STRONG_TURTLE_MASTER),

			new PotionDef("slow_falling", "Slow Falling", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.PHANTOM_MEMBRANE, "Phantom Membrane", Potions.SLOW_FALLING, "Slow Falling")
			), Potions.LONG_SLOW_FALLING, null),

			new PotionDef("wind_charged", "Wind Charged", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.BREEZE_ROD, "Breeze Rod", Potions.WIND_CHARGED, "Wind Charged")
			), null, null),

			new PotionDef("weaving", "Weaving", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.COBWEB, "Cobweb", Potions.WEAVING, "Weaving")
			), null, null),

			new PotionDef("oozing", "Oozing", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.SLIME_BLOCK, "Slime Block", Potions.OOZING, "Oozing")
			), null, null),

			new PotionDef("infested", "Infested", true, List.of(
					new BrewStepTemplate(Items.NETHER_WART, "Nether Wart", Potions.AWKWARD, "Awkward Potion"),
					new BrewStepTemplate(Items.STONE, "Stone", Potions.INFESTED, "Infested")
			), null, null)
	);

	public static final List<KitPreset> KIT_PRESETS = List.of(
			new KitPreset("Sword PvP", "3x Str II, 3x Speed II, 3x Fire Res, 3x Heal II (Splash)", List.of(
					new QueueEntryData("strength", Form.SPLASH, Modifier.STRONG, 3),
					new QueueEntryData("swiftness", Form.SPLASH, Modifier.STRONG, 3),
					new QueueEntryData("fire_resistance", Form.SPLASH, Modifier.EXTENDED, 3),
					new QueueEntryData("healing", Form.SPLASH, Modifier.STRONG, 3)
			)),
			new KitPreset("Mace PvP", "3x Str II, 3x Speed II, 3x Wind Charged, 3x Slow Falling", List.of(
					new QueueEntryData("strength", Form.SPLASH, Modifier.STRONG, 3),
					new QueueEntryData("swiftness", Form.SPLASH, Modifier.STRONG, 3),
					new QueueEntryData("wind_charged", Form.SPLASH, Modifier.BASE, 3),
					new QueueEntryData("slow_falling", Form.SPLASH, Modifier.EXTENDED, 3)
			)),
			new KitPreset("Survival / Boss", "3x Fire Res, 3x Regen, 3x Str II, 3x Night Vision", List.of(
					new QueueEntryData("fire_resistance", Form.DRINKABLE, Modifier.EXTENDED, 3),
					new QueueEntryData("regeneration", Form.DRINKABLE, Modifier.EXTENDED, 3),
					new QueueEntryData("strength", Form.DRINKABLE, Modifier.STRONG, 3),
					new QueueEntryData("night_vision", Form.DRINKABLE, Modifier.EXTENDED, 3)
			)),
			new KitPreset("Turtle Tank", "3x Turtle Master II, 3x Fire Res, 3x Heal II (Splash)", List.of(
					new QueueEntryData("turtle_master", Form.SPLASH, Modifier.STRONG, 3),
					new QueueEntryData("fire_resistance", Form.SPLASH, Modifier.EXTENDED, 3),
					new QueueEntryData("healing", Form.SPLASH, Modifier.STRONG, 3)
			))
	);

	public static PotionDef getById(String id) {
		for (PotionDef def : ALL_POTIONS) {
			if (def.id().equals(id)) {
				return def;
			}
		}
		return ALL_POTIONS.get(0);
	}

	public static String getItemDisplayName(Item item) {
		return item.getName().getString();
	}
}
