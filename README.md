# AdPVP

A Paper 1.21.11 practice-PvP gamemode plugin built for Java 21.

## Game modes
- Axe PvP
- Sword PvP
- Crystal PvP
- UHC
- Boxing (first to 100 registered hits)
- Mace PvP
- Spear PvP

## Included systems
- Black GUI with white and gold accents.
- Seven-mode selector and admin control GUI with a shared-default-kit editor for all seven modes.
- Matchmaking queues per mode; players are paired automatically.
- Direct player challenges and accept flow.
- Arena spawn 1 / spawn 2 support for each mode.
- Admins can customize each mode's shared default kit; players can save a personal kit.
- Survival inventory, armor, offhand, ender chest, XP, health, food, game mode and return location are isolated and saved before a session.
- Session recovery after disconnect or server restart.
- Match tracking, win/loss records, kills, deaths and ELO rating.
- ELO leaderboard and personal statistics.
- Spectator mode for active matches.
- Admin toggle for non-match open-world PvP.
- Lightweight event/tournament rounds with byes and winner progression.
- Selector item protection and configurable selector spawn.
- Persistent player data in `plugins/AdPVP/players.yml`.
- No worlds are generated automatically. Admins must configure both arena spawn points in existing worlds.

## Player commands
- `/adpvp gui` — open the mode selector.
- `/adpvp spawn` — teleport to the configured selector spawn.
- `/adpvp <mode>` — join that mode's matchmaking queue.
- `/adpvp duel <player> <mode>` — challenge a player.
- `/adpvp accept` — accept a pending challenge.
- `/adpvp kit` — open the active mode's personal kit editor.
- `/adpvp kit reset` — reset the active mode's personal kit to the current admin default.
- `/adpvp stats` — view ELO and win/loss stats.
- `/adpvp top` — view the ELO leaderboard.
- `/adpvp spectate <player>` — spectate an active match.
- `/adpvp leave` — leave queue/session/match and restore your original state.
- `/adpvp event join` — join an open event.

## Admin commands
- `/adpvp admin` — open the admin GUI and choose **Mode Default Kits**.
- `/adpvp kitadmin <mode>` — open a mode's shared default-kit editor.
- `/adpvp <mode> setspawn1` and `/adpvp <mode> setspawn2` — configure arena spawn points.
- `/adpvp pvp <on|off>` — toggle non-match open-world PvP.
- `/adpvp selector` — give yourself a protected mode-selector item.
- `/adpvp event start <mode>`, `/adpvp event round`, `/adpvp event end` — manage events.
- `/advocate setspawn` — set the selector spawn.

## Advanced systems
- 30-day ranked seasons with Bronze, Silver, Gold, Diamond, Master and Champion divisions.
- Match-only seasonal ELO changes (+25 for a win, -20 for a loss), seasonal leaderboard and ranked history.
- Persistent parties with leader invites, accept, leave/disband and a five-player cap. Party membership survives logout/restart; invitations are session-only.
- Daily missions: five eliminations and 30 minutes online, rewarding persistent points.
- Selectable kill effects: flame, happy-villager and end-rod particles; effects are unlocked through the points-based cosmetic shop.
- Kill-streak announcements at 3, 5 and 10 eliminations.
- Live hit-combo actionbar feedback.
- Rematch shortcut based on the last recorded direct opponent; it sends a normal duel request, and the opponent must accept.
- Persistent recent match summaries with mode, result, opponent and timestamp. These are records, not playable video replays.
- Profile GUI showing season rank, record and reward points.
- Advanced player data is stored separately in `plugins/AdPVP/advanced.yml`.

### Advanced commands
- `/adpvp advanced profile` — open your profile GUI.
- `/adpvp advanced season` — view the active season and reset date.
- `/adpvp advanced top` — seasonal ELO leaderboard.
- `/adpvp advanced history` — recent ranked results.
- `/adpvp advanced replay` — view saved match summaries.
- `/adpvp advanced rematch` — challenge your last recorded opponent again.
- `/adpvp advanced missions` — daily mission progress and points.
- `/adpvp advanced party create`, `invite <player>`, `accept`, `leave` — manage a five-player party.
- `/adpvp advanced shop` — view cosmetic prices and points.
- `/adpvp advanced shop buy <flame|happy|endrod>` — unlock a kill effect with mission points.
- `/adpvp advanced cosmetic <none|flame|happy|endrod>` — choose an unlocked kill effect.
- `/adpvp duel <player> <mode> [1|3|5]` — challenge someone to a single duel or best-of-3 / best-of-5 series.

## Arena setup
1. Stand at the first arena spawn and run `/adpvp <mode> setspawn1`.
2. Stand at the second arena spawn and run `/adpvp <mode> setspawn2`.
3. Repeat for each mode you want to enable.
4. Players can then queue from the GUI or use `/adpvp <mode>`.

## Build
JDK 21 + Maven: `mvn -B clean package`

Output: `target/AdPVP.jar`

GitHub Actions builds on pushes to `main` and can also be started manually. The workflow uploads the jar as the `AdPVP` artifact.
