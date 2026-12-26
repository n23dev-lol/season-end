# SeasonEnd 1.0.0

Paper / Purpur **1.21.x**, Java 21. Build: `mvn clean package` -> `target/SeasonEnd-1.0.0.jar`.
GitHub Actions builds it and publishes the jar to the release **latest**:
https://github.com/n23dev-lol/season-end/releases/tag/latest

## What it does
- **Dragon reward**: the player who lands the final blow on the Ender Dragon gets 1x Bedrock (config `dragon-reward`). Works on every dragon kill. Goes straight to the inventory, dropped at their feet if it is full.
- **Bedrock hint**: while a player holds a Bedrock block (main or off hand) the configured coordinates show on **their** action bar only. They lead to the Sovereign altar.
- **Dragon Egg hint**: the same for the Dragon Egg, with its own coordinates.
- Any plain Bedrock block or Dragon Egg works, nothing is special about the items.

Put `BEDROCK: 1` into the Sovereign forge recipe of MaceSMP (`forge.recipes.sovereign`) so the Bedrock can craft the Mace.

## Config
`config.yml`: reward item and amount, messages, and for each hint the coordinates (`world`, `x`, `y`, `z`) and text. `/seasonend reload` applies changes.

## Commands (permission `seasonend.admin`, default op)
- `/seasonend reload`
- `/seasonend give <player>` gives the dragon reward (for testing)
