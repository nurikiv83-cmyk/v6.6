package com.itzbroxxz.autobrewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BaseChestIndex {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path INDEX_PATH = FabricLoader.getInstance().getConfigDir().resolve("autobrewer_index.json");

	public static class IndexedChest {
		public int x;
		public int y;
		public int z;
		public long updatedAt;
		public Map<String, Integer> items = new HashMap<>();
		public List<String> enchantedBooks = new ArrayList<>();

		public String key() {
			return x + "," + y + "," + z;
		}

		public BlockPos toBlockPos() {
			return new BlockPos(x, y, z);
		}
	}

	private final Map<String, IndexedChest> chests = new LinkedHashMap<>();

	public void load() {
		chests.clear();
		if (!Files.exists(INDEX_PATH)) return;
		try {
			String json = Files.readString(INDEX_PATH);
			IndexedChest[] arr = GSON.fromJson(json, IndexedChest[].class);
			if (arr != null) {
				for (IndexedChest c : arr) {
					if (c != null) {
						if (c.items == null) c.items = new HashMap<>();
						if (c.enchantedBooks == null) c.enchantedBooks = new ArrayList<>();
						chests.put(c.key(), c);
					}
				}
			}
		} catch (Exception ignored) {
		}
	}

	public void save() {
		try {
			Files.createDirectories(INDEX_PATH.getParent());
			Files.writeString(INDEX_PATH, GSON.toJson(chests.values()));
		} catch (IOException ignored) {
		}
	}

	public void recordContainer(BlockPos pos, GenericContainerScreenHandler handler) {
		if (pos == null || handler == null) return;
		IndexedChest entry = new IndexedChest();
		entry.x = pos.getX();
		entry.y = pos.getY();
		entry.z = pos.getZ();
		entry.updatedAt = System.currentTimeMillis();

		int containerSlots = handler.getRows() * 9;
		for (int i = 0; i < containerSlots; i++) {
			ItemStack stack = handler.getSlot(i).getStack();
			if (stack.isEmpty()) continue;
			String itemId = Registries.ITEM.getId(stack.getItem()).toString();
			entry.items.merge(itemId, stack.getCount(), Integer::sum);

			if (stack.isOf(Items.ENCHANTED_BOOK)) {
				ItemEnchantmentsComponent ench = stack.get(DataComponentTypes.STORED_ENCHANTMENTS);
				if (ench != null && !ench.isEmpty()) {
					StringBuilder sb = new StringBuilder();
					ench.getEnchantments().forEach(e -> {
						if (sb.length() > 0) sb.append(", ");
						String name = e.getKey().map(k -> k.getValue().getPath()).orElse("unknown");
						sb.append(name).append(" ").append(ench.getLevel(e));
					});
					if (sb.length() > 0) {
						entry.enchantedBooks.add(sb.toString());
					}
				}
			}
		}

		chests.put(entry.key(), entry);
		save();
	}

	public int getChestCount() {
		return chests.size();
	}

	public void clear() {
		chests.clear();
		save();
	}

	public int getTotalItemCount(Item item) {
		String id = Registries.ITEM.getId(item).toString();
		int total = 0;
		for (IndexedChest c : chests.values()) {
			total += c.items.getOrDefault(id, 0);
		}
		return total;
	}

	public BlockPos findBestChestForItem(Item item) {
		String id = Registries.ITEM.getId(item).toString();
		IndexedChest best = null;
		int bestCount = 0;
		for (IndexedChest c : chests.values()) {
			int count = c.items.getOrDefault(id, 0);
			if (count > bestCount) {
				bestCount = count;
				best = c;
			}
		}
		return best != null ? best.toBlockPos() : null;
	}

	public BlockPos findChestWithEnchantedBook(String keyword) {
		String lower = keyword == null ? "" : keyword.toLowerCase(Locale.ROOT);
		for (IndexedChest c : chests.values()) {
			for (String book : c.enchantedBooks) {
				if (lower.isEmpty() || book.toLowerCase(Locale.ROOT).contains(lower)) {
					return c.toBlockPos();
				}
			}
		}
		return null;
	}

	public List<Map.Entry<String, Integer>> getAggregatedItems(String filter) {
		Map<String, Integer> totals = new HashMap<>();
		for (IndexedChest c : chests.values()) {
			for (Map.Entry<String, Integer> e : c.items.entrySet()) {
				String shortName = e.getKey().replace("minecraft:", "").replace('_', ' ');
				if (filter == null || filter.isBlank() || shortName.toLowerCase(Locale.ROOT).contains(filter.trim().toLowerCase(Locale.ROOT))) {
					totals.merge(shortName, e.getValue(), Integer::sum);
				}
			}
		}
		List<Map.Entry<String, Integer>> list = new ArrayList<>(totals.entrySet());
		list.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed());
		return list;
	}

	public String buildSummaryForAI() {
		if (chests.isEmpty()) {
			return "No chests indexed yet (player needs to open base chests once so the bot can memorize them).";
		}
		StringBuilder sb = new StringBuilder();
		sb.append("Indexed chests: ").append(chests.size()).append(". Totals: ");
		List<Map.Entry<String, Integer>> top = getAggregatedItems("");
		int limit = Math.min(35, top.size());
		for (int i = 0; i < limit; i++) {
			if (i > 0) sb.append(", ");
			sb.append(top.get(i).getKey()).append("=").append(top.get(i).getValue());
		}
		List<String> allBooks = new ArrayList<>();
		for (IndexedChest c : chests.values()) {
			allBooks.addAll(c.enchantedBooks);
		}
		if (!allBooks.isEmpty()) {
			sb.append(". Enchanted books: ").append(String.join("; ", allBooks.subList(0, Math.min(15, allBooks.size()))));
		}
		return sb.toString();
	}
}
