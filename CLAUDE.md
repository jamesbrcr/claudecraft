# ClaudeCraft: notes for Claude

A Fabric mod for **Minecraft 26.3** that lets the player talk to **Claude Code** from inside the game: a laptop block or item, a status light on the HUD, and a mini screen while the laptop is held in the offhand. User-facing docs (controls, every command, settings) are in `README.md`. Keep that file up to date whenever commands or behaviour change.

## Build and run

- `./gradlew build` (Windows: `gradlew.bat build`) creates `build/libs/claudecraft-<version>.jar`.
- `./gradlew runClient` launches a dev Minecraft. Its game folder is `run/`, so settings are in `run/config/claudecraft.json`.
- Minecraft 26.3 needs **Java 25**. Gradle downloads it automatically through `gradle/gradle-daemon-jvm.properties` (Loom itself won't run on an older JVM), so don't ask the user to install Java.
- Versions are in `gradle.properties`: Minecraft 26.3, Loader 0.20.1, Loom 1.19-SNAPSHOT (plugin id `net.fabricmc.fabric-loom`), Fabric API 0.167.0+26.3.
- The project uses split source sets. `src/main` is common code (block, item, registration) and must not import client classes. `src/client` is everything else.
- Restarting the dev client kills the running game. **Ask the user before restarting it**, because they may be in a world.

## Minecraft 26.x API: check before you write

26.x is unobfuscated and uses Mojang names. There's no Yarn, and many APIs changed from 1.21. Don't write from memory: inspect the real classes. They're in the Loom cache:

- Minecraft: `~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-{common,clientonly}-deobf/26.3/*.jar`
- Fabric API modules: `~/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/`
- Use `javap` from the Java 25 in `~/.gradle/jdks/`. An older `javap` can't read these class files.

Gotchas already found:

| Old name / habit | 26.3 reality |
|---|---|
| `ResourceLocation` | `Identifier` (`Identifier.fromNamespaceAndPath`) |
| `GuiGraphics`, `render(...)` | `GuiGraphicsExtractor`; screens override `extractRenderState` / `extractBackground` |
| `mc.screen`, `mc.setScreen` | `mc.gui.screen()`, `mc.gui.setScreen(...)` |
| `mc.getToastManager()` | `mc.gui.toastManager()` |
| `mc.gui.getChat()` | `mc.gui.hud.getChat()` |
| `options.hideGui` | `mc.gui.hud.isHidden()` |
| Fabric `KeyBindingHelper` | `KeyMappingHelper` (`fabric-key-mapping-api-v1`); categories via `KeyMapping.Category.register(id)` |
| Fabric `HudRenderCallback` | `HudElementRegistry.addLast(id, HudElement)`; `HudElement.extractRenderState(g, delta)` |
| Item groups API | `CreativeModeTabEvents.modifyOutputEvent(key)` (`fabric-creative-tab-api-v1`) |
| Block `codec()` | No longer required on `HorizontalDirectionalBlock` |
| Text colours | Must include alpha (`0xFFRRGGBB`) or the text is invisible |
| Key events | `keyPressed(KeyEvent)`, `charTyped(CharacterEvent)` records |
| Some `SoundEvents` | Are `Holder.Reference`, so call `.value()` before `SimpleSoundInstance.forUI(..., vol, pitch)` |

## How talking to Claude works (`ClaudeSession`)

The mod runs the real `claude` CLI as a child process, so it uses the user's subscription and **never the paid API**. Don't switch it to the Anthropic SDK or API keys. The command is:

```
claude -p --input-format stream-json --output-format stream-json --verbose
       --permission-prompt-tool stdio --permission-mode <manual> --append-system-prompt <...>
       [--add-dir <dir>]... [--model <m>] [--resume <lastSessionId>]
```

- **Input:** write `{"type":"user","message":{"role":"user","content":"..."}}` as one JSON line on stdin.
- **Output events used:**
  - `system/init`: gives `session_id`, saved in the config for `--resume`.
  - `assistant`: content blocks. `text` becomes a chat entry; `tool_use` becomes a tool line.
  - `control_request` with `request.subtype == "can_use_tool"`: a permission prompt. Reply with `{"type":"control_response","response":{"subtype":"success","request_id":..., "response":{"behavior":"allow","updatedInput":<input>}}}` or `{"behavior":"deny","message":...}`.
  - `system/post_turn_summary` with `status_category == "blocked"`: Claude ended the turn with a question. That's the yellow "needs you" state, and `needs_action` holds the question.
  - `result`: the turn is over. Check `is_error`.
- **Stop:** send `{"type":"control_request","request_id":<uuid>,"request":{"subtype":"interrupt"}}`.
- `--permission-prompt-tool stdio` is required. Without it, permission prompts are silently auto-denied.
- **Status values:** IDLE grey, WORKING orange spinner, NEEDS_YOU yellow, DONE green, ERROR red.
- The **New** button starts a new conversation and clears `lastSessionId`. **Stop** interrupts the current turn.
- `ClaudeSession.resolveClaudeExecutable` uses `claudePath` from the config if set. On Windows it then checks `~\.local\bin\claude.exe`, `~\.claude\local\claude.exe` and `%APPDATA%\npm\claude.cmd`; on Mac/Linux the usual install paths. Otherwise it falls back to PATH.
- **Setup check (`ClaudeSession.Setup`):** opening the laptop runs `claude auth status` in the background (JSON with `loggedIn`) until the result is READY. Failing to start the process means NOT_INSTALLED. While not READY the laptop shows setup steps instead of the chat, with **Install Claude Code** (opens `INSTALL_URL` through Minecraft's link prompt), **Sign in** (opens a terminal running `claude auth login`) and **Try again**. A message sent while signed out comes back as an `assistant` event with `"error":"authentication_failed"` and a `result` of "Not logged in · Please run /login"; that also switches to NOT_LOGGED_IN. Never collect credentials in-game: sign-in always goes through Claude Code's own browser flow.
- `docs/` holds README images: `banner.svg` (pixel title plus the Claude Code mascot dressed as Steve), `clawd-steve.svg`, and `crafting-recipe.png` (the crafting grid with a laptop rendered from the real model in the result slot).

## Decisions the user made (keep these)

- **Claude's words never go into Minecraft chat.** They show only on the laptop window or the offhand mini screen. The one exception is the opt-in `/claudecraft echo on` (config `echoRepliesToChat`, default false). The setting was renamed so an older `echoToChat: true` value is ignored.
- Toasts say only that Claude is done or needs you, with "Press K to …". They never include the reply text. There's no toast while the laptop is in the offhand.
- **With the laptop in the offhand**, chat messages go to Claude and are blocked from the server (`ClientSendMessageEvents.ALLOW_CHAT`):
  - `!msg` goes to public chat.
  - `yes`/`y`/`allow`/`ok`/`sure` and `no`/`n`/`deny`/`nope` answer a pending permission request.
  - Nothing is echoed into chat.
- The offhand mini screen **stays on the left side**, even while chat is open. Don't move it.
- **K opens *and* closes** the laptop. The message box starts unselected, so K closes it; any other character focuses the box and types. After sending, the box is deselected again.
- **Laptop needed by default.** K and `/claude` (both forms) only work with a laptop in the inventory or offhand; right-clicking a placed laptop always works. `/claudecraft anywhere on` (config `accessAnywhere`, default false) removes the requirement. Other `/claudecraft` commands always work.
- `/claudecraft key <key>` rebinds the open/close key. If any other keybinding already uses the key, it refuses and names that binding. Esc isn't allowed.
- Every command must stay client-side (Fabric client commands) and be listed in `/claudecraft help` (the `HELP` array in `ClaudeCraftClient`) **and** in `README.md`.
- Default working folder: `.minecraft/claudecraft-workspace`. Extra folders, such as school work, are added with `/claudecraft adddir`, which keeps the conversation.

## Files

| File | Role |
|---|---|
| `src/main/java/dev/claudecraft/ClaudeCraft.java` | Registers the block and item, the creative tab entry, and `openLaptopHook` (the common-to-client bridge) |
| `src/main/java/dev/claudecraft/block/LaptopBlock.java` | Placeable laptop that faces the player and opens the screen on right-click |
| `src/main/java/dev/claudecraft/item/LaptopItem.java` | Places the laptop block. Right-clicking the air deliberately does nothing (user decision) |
| `src/client/java/dev/claudecraft/client/ClaudeCraftClient.java` | Key binding, commands, help, chat routing, HUD registration |
| `src/client/java/dev/claudecraft/client/ClaudeSession.java` | The `claude` process, event parsing, state |
| `src/client/java/dev/claudecraft/client/ClaudeConfig.java` | `config/claudecraft.json` |
| `src/client/java/dev/claudecraft/client/LaptopScreen.java` | Chat window in the style of the desktop app |
| `src/client/java/dev/claudecraft/client/StatusHud.java` | Status light and offhand mini screen |
| `src/client/java/dev/claudecraft/client/Notifier.java` | Sounds, toasts, optional chat echo |
| `src/main/resources/assets/claudecraft/` | Block model, blockstate, item definition, textures (16×16 PNGs generated by script), lang |
| `src/main/resources/data/claudecraft/` | Recipe and loot table |

## Testing

There are no automated tests. After changes, run `./gradlew build`, then (with the user's OK) `./gradlew runClient`. Check the log for `ClaudeCraft loaded` and for errors mentioning `claudecraft`, missing models or missing textures. In-game behaviour can only be confirmed by the user, so say what you couldn't verify.
