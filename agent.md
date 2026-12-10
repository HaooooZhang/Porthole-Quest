# Porthole Quest Forge Development

- Use the single Forge project, Java 17 and the `ink.myumoon.portholequest` package. Read the [port plan](docs/implementation/1.20.1-forge-port-plan.md) before starting a migration stage.
- Keep the registration of `portholequest:quest_journal` on both physical sides. Require the Forge AUI dependency on both sides for its handshake, and keep journal rendering, client FTBQ access and UI state in the physical-client path. The common item posts `QuestJournalOpenEvent` on the logical client for the journal controller.
- For FTBQ integration changes, consult the API comparison in the port plan. FTBQ owns task state, rewards and networking. Read its synchronized state into snapshots and send user intent through its native messages.
- For AUI changes, use the actual Forge 1.2.9 artifact and authored HTML, CSS and textures. Bind DOM listeners to the current document and check layout and input in the game.
- Run the Wrapper on JDK 17. Record build, startup, and gameplay evidence separately. Verify the dedicated server and a client connection whenever the shared entrypoint or installation requirements change.
