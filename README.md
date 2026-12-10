# Porthole Quest for Forge 1.20.1

Porthole Quest adds an RPG-style journal for FTB Quests. This branch is being ported from Minecraft 1.21.1 NeoForge. Press J in-game or right-click the Quest Journal to browse chapters and tasks synced by FTB Quests. Find the journal in Tools & Utilities or use `portholequest:quest_journal` in commands and FTBQ rewards. The journal includes chapter-group tabs, filters, quest and chapter details, a paginated description reader, and dependency flowcharts. Press X from a chapter or quest to open its flowchart. Use the quest detail page to submit manual tasks and collect available rewards. Press Space or use the Pin button to toggle tracking in the FTB Quests HUD. Journal settings are available under Mods → Porthole Quest → Config.

## Installation baseline

Use Minecraft 1.20.1, Forge 47.4.28 and Java 17. Install Porthole Quest, Architectury API 9.2.14, FTB Library 2001.2.13, FTB Teams 2001.3.2, FTB Quests 2001.4.22 and ApricityUI 1.2.9 for Forge on both the client and the server. This ApricityUI release requires matching network channels during the Forge handshake.

## Development

Run the Gradle Wrapper with JDK 17. `gradlew.bat build` builds the reobfuscated JAR in `build/libs`. Run `gradlew.bat check checkQuestFlowchartSimulator` to check the journal model and flowchart geometry. `gradlew.bat runClient` uses `run/client`, and `gradlew.bat runServer` uses `run/server`. Both development runs include ApricityUI. On Unix, use `bash ./gradlew` in place of `gradlew.bat`.

See the [port plan](docs/implementation/1.20.1-forge-port-plan.md) for the migration order and verification status.
