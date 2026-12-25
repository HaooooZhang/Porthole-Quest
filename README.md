# Porthole Quest

**Your next quest mod is the one you already know.**

Porthole Quest adds an RPG-style quest journal to **FTB Quests**. Press **J** to browse chapters, read quest descriptions, submit items, and claim rewards. Your team keeps the same progress, and modpack authors can keep using the FTB Quests editor.

## The quest journal

Browse chapters and quests on the left and read the selected quest on the right. Use the tabs to switch between chapter groups or filter the list by quest status. Longer descriptions open in a separate reader with pages you can turn at your own pace.

### Familiar by design

Keep writing quests in FTB Quests, including formatted text and images. Porthole Quest uses the existing descriptions, objectives, dependencies, and rewards to build each journal entry. You don't need to maintain a second set of descriptions or configure individual pages.

### Quest tracking

Select a quest and press **Space** to pin it to your HUD. Press **Space** again to unpin it. The standard FTB Quests HUD stays active by default. To use the journal's visual style for pinned quests, enable `hud.replacePinnedQuestHud` in the client configuration.

### Quest flowchart

Press **X** on a chapter or quest to see how quests connect. Follow a branch back to its prerequisites or look ahead to see what comes next. Porthole Quest lays out the chart automatically using the dependencies defined in FTB Quests.

## Installation

Use the builds for **Minecraft 1.21.1** and **NeoForge**. For multiplayer, install Porthole Quest on both the client and the server.

| Component | Version | Install on |
| --- | --- | --- |
| NeoForge | 21.1.256 or later | Client and server |
| Java | 21 | Client and server |
| Porthole Quest | Matching versions | Client and server |
| FTB Quests | 2101.1.42 or later | Client and server |
| Architectury API, FTB Library, FTB Teams | 13.0.11+, 2101.1.41+, 2101.1.9+ respectively | Client and server |
| FTB XMod Compat (optional) | 21.1.14+ when installed | Client and server |
| ApricityUI (full) | 1.3.3 or later | Client only |

## Default controls

| Key | Action |
| --- | --- |
| **J** | Open the quest journal in game |
| **X** | Open the flowchart for the selected chapter or quest |
| **Space** | Pin or unpin the selected quest |

You can rebind these keys in Minecraft's controls or right-click the **Quest Journal** item to open the journal.

## For modpack authors

The Quest Journal (`portholequest:quest_journal`) is available in the **Tools & Utilities** creative tab and has no default crafting recipe. You can give it to players as a starting item or offer it as an FTB Quests reward.

### Set the reading order

Enable editing in FTB Quests, close its editor and run `/pq order` or `/portholequest order`. Open the journal with **J**, `/pq open` or `/portholequest open`. Drag rows within a chapter. You can switch chapters before saving. **Restore automatic** resets the selected chapter when you save. The order affects journal lists only. Quest prerequisites, visibility, rewards and the flowchart keep their existing rules.

Include `config/portholequest/quest_order.json` in your pack or server distribution. The server loads it at startup and syncs it to players. Singleplayer worlds in the same instance share the file. Newly added entries appear after manually ordered ones. Back up this file before editing it outside the game and restart the server after changes.

### Client options

To customize the journal, edit `config/portholequest-client.toml` on the client. Here are a few settings you can include in your pack.

| Setting | Default | Effect |
| --- | --- | --- |
| `journal.defaultChapterExpanded` | `true` | Start with chapters expanded |
| `journal.showChapterProgress` | `false` | Show progress in the chapter list |
| `journal.showChapterDetailProgress` | `true` | Show progress on the chapter detail page |
| `journal.flowchartEnabled` | `true` | Set to `false` to hide the flowchart button and disable its shortcut |
| `hud.replacePinnedQuestHud` | `false` | Use the Porthole Quest HUD for pinned quests |

## Development

Use JDK 21 and the included Gradle Wrapper. On Windows, replace `./gradlew` with `.\gradlew.bat`.

```sh
./gradlew build
./gradlew check checkQuestFlowchartSimulator
./gradlew runClient
./gradlew runServer
```

The build writes the mod JAR to `build/libs/`. The flowchart simulator checks the layout of quest nodes and connections.
