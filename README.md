# AutoBrewer AI v5 — Minecraft 1.21.11 (Fabric Client Mod)

All-in-one client-side AI base automation bot with a minimalist 6-tab GUI (`Order` | `Potions` | `Storage` | `Queue` | `Kits` | `Setup`).

## What's New in v5
- **Gemini AI Order Chat (`Order` tab):** type natural requests in any language (e.g., *"craft a netherite helmet and enchant it as high as possible"*, *"9 splash strength II"*). Gemini reads your live **Base Chest Index** and XP level, builds a structured execution plan, and reports any missing items or XP clearly in chat.
- **Full-Base Chest Memory Index (`Storage` tab):** every chest, double chest, barrel, or shulker you open is automatically indexed into `config/autobrewer_index.json` with exact item counts and enchanted books.
- **Smart Dual Navigation (`BaseNavigator`):** automatically detects **Baritone** if installed (via runtime reflection — no LGPL code bundled) for multi-floor pathfinding, or seamlessly falls back to the built-in lightweight **A* Base Walker**.
- **Full Crafting & Upgrade Pipeline:** Crafting Table (armor/swords/tools/golden apples), Enchanting Table (auto highest-tier affordable enchant with lapis), Anvil (book combining), Smithing Table (Diamond → Netherite upgrade), Brewing Stands (all 19 potions, Drinkable/Splash/Lingering), and Output Chest deposit.
- **Multilingual `/msg` + Chat Mention AI Reply:** detects both private `/msg` messages and public chat mentions of the account username, replying naturally in the sender's language via Gemini API (`x-goog-api-key` header — supports new `AQ.` keys).
- **Per-Account Isolation:** every toggle starts `OFF` per Minecraft window.

## Build via GitHub Actions
Upload all files (including `.github/workflows/build.yml`) to a GitHub repository and download `autobrewer-1.21.11-jar` from **Actions**.
