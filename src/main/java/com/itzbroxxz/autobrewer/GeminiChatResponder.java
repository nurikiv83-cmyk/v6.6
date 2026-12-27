package com.itzbroxxz.autobrewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Next-gen Gemini AI brain with:
 * - Multi-turn conversation memory (remembers context in both Order chat and player /msg threads!)
 * - Full live base awareness (indexed chests, player XP, linked stations, HP, active task)
 * - Automatic language matching (Uzbek, Russian, English, Turkish, etc.)
 * - x-goog-api-key header (supports new AQ. Authentication Keys and legacy AIza keys)
 */
public class GeminiChatResponder {
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(12))
			.build();

	private static final int MAX_ORDER_MEMORY = 6;
	private static final int MAX_PLAYER_MEMORY = 4;

	private static final List<Pattern> MSG_PATTERNS = List.of(
			Pattern.compile("^([A-Za-z0-9_]{3,16}) whispers to you: (.+)$", Pattern.CASE_INSENSITIVE),
			Pattern.compile("^\\[([A-Za-z0-9_]{3,16}) -> (?:me|you)] (.+)$", Pattern.CASE_INSENSITIVE),
			Pattern.compile("^([A-Za-z0-9_]{3,16}) -> (?:me|you):? (.+)$", Pattern.CASE_INSENSITIVE),
			Pattern.compile("^\\(From ([A-Za-z0-9_]{3,16})\\) (.+)$", Pattern.CASE_INSENSITIVE)
	);

	private static final Pattern PUBLIC_CHAT_PATTERN = Pattern.compile(
			"^(?:\\[[^]]+]\\s*)?<([A-Za-z0-9_]{3,16})>\\s*(.+)$"
	);

	private final Map<String, Long> lastReplyAt = new ConcurrentHashMap<>();
	private final Map<String, Deque<String>> playerMemory = new ConcurrentHashMap<>();
	private final Deque<String> orderMemory = new ArrayDeque<>();
	private boolean sessionEnabled = false; // Strictly per-account toggle

	public boolean isSessionEnabled() {
		return sessionEnabled;
	}

	public void setSessionEnabled(boolean enabled) {
		this.sessionEnabled = enabled;
	}

	public void register() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) handleIncoming(message.getString());
		});
		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
			handleIncoming(message.getString());
		});
	}

	private void handleIncoming(String raw) {
		if (!sessionEnabled || raw == null || raw.isBlank()) return;

		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.player == null || client.getNetworkHandler() == null) return;

		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		String apiKey = cfg.geminiApiKey == null ? "" : cfg.geminiApiKey.trim();
		if (apiKey.isEmpty()) return;

		String cleaned = raw.replaceAll("§[0-9a-fk-orA-FK-OR]", "").trim();
		String myName = client.getSession() != null ? client.getSession().getUsername() : "";

		String senderName = null;
		String body = null;
		boolean isPrivate = false;
		for (Pattern p : MSG_PATTERNS) {
			Matcher m = p.matcher(cleaned);
			if (m.matches()) {
				senderName = m.group(1);
				body = m.group(2).trim();
				isPrivate = true;
				break;
			}
		}

		if (senderName == null && !myName.isBlank()) {
			Matcher pm = PUBLIC_CHAT_PATTERN.matcher(cleaned);
			if (pm.matches()) {
				String candidate = pm.group(1);
				String text = pm.group(2).trim();
				if (!candidate.equalsIgnoreCase(myName) && text.toLowerCase().contains(myName.toLowerCase())) {
					senderName = candidate;
					body = text;
					isPrivate = false;
				}
			}
		}

		if (senderName == null || body == null || body.isEmpty() || senderName.equalsIgnoreCase(myName)) return;

		long now = System.currentTimeMillis();
		long cooldownMs = Math.max(2, cfg.aiCooldownSeconds) * 1000L;
		Long prev = lastReplyAt.get(senderName.toLowerCase());
		if (prev != null && (now - prev) < cooldownMs) return;
		lastReplyAt.put(senderName.toLowerCase(), now);

		String key = senderName.toLowerCase();
		Deque<String> history = playerMemory.computeIfAbsent(key, k -> new ArrayDeque<>());
		String historyText = history.isEmpty() ? "(first message)" : String.join(" | ", history);
		pushBounded(history, senderName + ": " + body, MAX_PLAYER_MEMORY);

		String liveContext = buildLiveBaseContext(client);
		String systemPrompt = "You are a witty, natural, friendly real Minecraft player replying in chat. "
				+ "ALWAYS reply in the EXACT same language the sender wrote in (Uzbek, Russian, English, Turkish, etc.). "
				+ "Keep replies crisp (1-2 short sentences, under 180 chars), no markdown, no asterisks. "
				+ "Recent conversation with " + senderName + ": " + historyText + ". "
				+ "Your current game state: " + liveContext;

		String userPrompt = "Player " + senderName + " said: " + body;
		boolean replyPrivate = isPrivate;
		String finalSender = senderName;
		String finalBody = body;

		callGeminiAsync(apiKey, cfg.geminiModel, systemPrompt, userPrompt, false, replyText -> {
			if (replyText == null || replyText.isBlank() || replyText.startsWith("__ERR__:")) return;
			String safeReply = replyText.replace("\n", " ").replace("\r", " ").trim();
			if (safeReply.length() > 200) safeReply = safeReply.substring(0, 197) + "...";
			pushBounded(history, "Me: " + safeReply, MAX_PLAYER_MEMORY);
			String finalReply = safeReply;
			client.execute(() -> {
				if (client.player != null && client.getNetworkHandler() != null) {
					if (replyPrivate) {
						AutoBrewerClient.WEBHOOK.sendAlert(cfg, "Incoming /msg from " + finalSender, finalBody + "\nAI Reply: " + finalReply);
						client.getNetworkHandler().sendChatCommand("msg " + finalSender + " " + finalReply);
					} else {
						client.getNetworkHandler().sendChatMessage(finalSender + ", " + finalReply);
					}
					client.player.sendMessage(Text.literal("§7[AI Reply → " + finalSender + "] §f" + finalReply), false);
				}
			});
		});
	}

	public void planOrderAsync(MinecraftClient client, String userRequest, Consumer<String> onResult) {
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		String apiKey = cfg.geminiApiKey == null ? "" : cfg.geminiApiKey.trim();
		if (apiKey.isEmpty()) {
			onResult.accept("{\"reply\":\"Please paste your Gemini API key in the Setup tab first.\",\"actions\":[]}");
			return;
		}

		String liveContext = buildLiveBaseContext(client);
		String recentHistory = orderMemory.isEmpty() ? "(none)" : String.join(" | ", orderMemory);
		pushBounded(orderMemory, "User: " + userRequest, MAX_ORDER_MEMORY);

		String systemPrompt = "You are an elite, hyper-intelligent autonomous Minecraft 1.21.11 base AI controller. "
				+ "Return STRICT JSON ONLY with keys: \"reply\" (short, confident, natural message in the SAME language the user typed), "
				+ "\"actions\" (array of step objects). Valid action types: "
				+ "{\"type\":\"craft\",\"item\":\"diamond_helmet|diamond_chestplate|diamond_leggings|diamond_boots|diamond_sword|diamond_axe|diamond_pickaxe|iron_helmet|iron_chestplate|iron_leggings|iron_boots|iron_sword|shield|golden_apple\"}, "
				+ "{\"type\":\"enchant\",\"item\":\"<item_id>\"}, "
				+ "{\"type\":\"anvil_combine\",\"item\":\"<item_id>\",\"book_hint\":\"protection|sharpness|unbreaking|mending|efficiency|power\"}, "
				+ "{\"type\":\"smith_netherite\",\"item\":\"netherite_helmet|netherite_chestplate|netherite_leggings|netherite_boots|netherite_sword|netherite_axe|netherite_pickaxe\"}, "
				+ "{\"type\":\"brew\",\"potion_id\":\"strength|swiftness|fire_resistance|healing|regeneration|night_vision|invisibility|leaping|water_breathing|poison|slowness|harming|weakness|turtle_master|slow_falling|wind_charged|weaving|oozing|infested\",\"form\":\"DRINKABLE|SPLASH|LINGERING\",\"modifier\":\"BASE|EXTENDED|STRONG\",\"count\":3}, "
				+ "{\"type\":\"deposit\"}. "
				+ "Be smart: for max netherite armor/weapons, plan craft -> enchant -> anvil_combine -> smith_netherite -> deposit. "
				+ "If user asks a general question or status check without ordering an action, answer smartly with \"actions\":[]. "
				+ "Recent Order Chat memory: " + recentHistory + ". "
				+ "Live Base Context: " + liveContext;

		callGeminiAsync(apiKey, cfg.geminiModel, systemPrompt, userRequest, true, response -> {
			if (response == null || response.isBlank()) {
				onResult.accept("{\"reply\":\"Could not reach Gemini API. Check your AQ. key or internet.\",\"actions\":[]}");
			} else {
				try {
					JsonObject parsed = JsonParser.parseString(response).getAsJsonObject();
					if (parsed.has("reply")) {
						pushBounded(orderMemory, "AI: " + parsed.get("reply").getAsString(), MAX_ORDER_MEMORY);
					}
				} catch (Exception ignored) {
				}
				onResult.accept(response);
			}
		});
	}

	private String buildLiveBaseContext(MinecraftClient client) {
		AutoBrewerConfig cfg = AutoBrewerClient.CONTROLLER.getConfig();
		StringBuilder sb = new StringBuilder();
		if (client.player != null) {
			sb.append("XP lvl=").append(client.player.experienceLevel)
					.append(", HP=").append((int) client.player.getHealth()).append("/20. ");
		}
		sb.append("Task: ").append(AutoBrewerClient.ORDER_EXECUTOR.isRunning()
				? AutoBrewerClient.ORDER_EXECUTOR.getStatus()
				: (AutoBrewerClient.CONTROLLER.isEnabled()
				? "Brewing " + AutoBrewerClient.CONTROLLER.getSelectedSummary()
				: "Idle")).append(". ");
		sb.append("Linked stations: Stands=").append(cfg.linkedStands.size())
				.append(", Craft=").append(cfg.craftingTable != null)
				.append(", Enchant=").append(cfg.enchantingTable != null)
				.append(", Anvil=").append(cfg.anvil != null)
				.append(", Smithing=").append(cfg.smithingTable != null)
				.append(", Supply=").append(cfg.supplyChest != null)
				.append(", Output=").append(cfg.outputChest != null)
				.append(", Water=").append(cfg.waterSource != null).append(". ");
		sb.append("Navigator: ").append(AutoBrewerClient.NAVIGATOR.isBaritoneAvailable() && cfg.useBaritone ? "Baritone" : "Built-in 3D A*").append(". ");
		sb.append(AutoBrewerClient.CHEST_INDEX.buildSummaryForAI());
		return sb.toString();
	}

	private static void pushBounded(Deque<String> deque, String item, int maxSize) {
		deque.addLast(item);
		while (deque.size() > maxSize) {
			deque.removeFirst();
		}
	}

	private void callGeminiAsync(String apiKey, String model, String systemPrompt,
	                             String userPrompt, boolean jsonMode, Consumer<String> callback) {
		String safeModel = (model == null || model.isBlank()) ? "gemini-2.5-flash" : model.trim();
		String url = "https://generativelanguage.googleapis.com/v1beta/models/" + safeModel + ":generateContent";

		JsonObject root = new JsonObject();

		JsonObject sysInstruction = new JsonObject();
		JsonArray sysParts = new JsonArray();
		JsonObject sysText = new JsonObject();
		sysText.addProperty("text", systemPrompt);
		sysParts.add(sysText);
		sysInstruction.add("parts", sysParts);
		root.add("system_instruction", sysInstruction);

		JsonArray contents = new JsonArray();
		JsonObject userContent = new JsonObject();
		JsonArray userParts = new JsonArray();
		JsonObject userText = new JsonObject();
		userText.addProperty("text", userPrompt);
		userParts.add(userText);
		userContent.add("parts", userParts);
		contents.add(userContent);
		root.add("contents", contents);

		JsonObject genConfig = new JsonObject();
		genConfig.addProperty("maxOutputTokens", jsonMode ? 2048 : 256);
		genConfig.addProperty("temperature", jsonMode ? 0.2 : 0.75);
		if (jsonMode) {
			genConfig.addProperty("responseMimeType", "application/json");
		}
		root.add("generationConfig", genConfig);

		HttpRequest req = HttpRequest.newBuilder()
				.uri(URI.create(url))
				.timeout(Duration.ofSeconds(15))
				.header("Content-Type", "application/json")
				.header("x-goog-api-key", apiKey.trim())
				.POST(HttpRequest.BodyPublishers.ofString(root.toString(), StandardCharsets.UTF_8))
				.build();

		HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
				.thenAccept(res -> {
					if (res.statusCode() != 200) {
						String reason = extractApiError(res.body());
						if (jsonMode) {
							callback.accept("__ERR__:Gemini HTTP " + res.statusCode() + ": " + reason);
						} else {
							callback.accept(null);
						}
						return;
					}
					callback.accept(extractReplyText(res.body()));
				})
				.exceptionally(err -> {
					if (jsonMode) {
						Throwable c = err.getCause() != null ? err.getCause() : err;
						String msg = c.getMessage() != null ? c.getMessage() : c.getClass().getSimpleName();
						callback.accept("__ERR__:Network error: " + msg);
					} else {
						callback.accept(null);
					}
					return null;
				});
	}

	private static String extractReplyText(String json) {
		try {
			JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
			JsonArray candidates = obj.getAsJsonArray("candidates");
			if (candidates == null || candidates.isEmpty()) return null;
			JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
			JsonArray parts = content.getAsJsonArray("parts");
			if (parts == null || parts.isEmpty()) return null;
			return parts.get(0).getAsJsonObject().get("text").getAsString();
		} catch (Exception e) {
			return null;
		}
	}

	private static String extractApiError(String json) {
		if (json == null || json.isBlank()) return "Empty error body";
		try {
			JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
			if (obj.has("error") && obj.getAsJsonObject("error").has("message")) {
				return obj.getAsJsonObject("error").get("message").getAsString();
			}
		} catch (Exception ignored) {
		}
		String flat = json.replace("\n", " ").trim();
		return flat.length() > 100 ? flat.substring(0, 99) + "..." : flat;
	}
}
