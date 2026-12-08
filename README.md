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
- Seven-mode selector and admin control GUI with a dedicated shared-default-kit editor for all seven modes.
- Matchmaking queues per mode; players are paired automatically.
- Direct player challenges and accept flow.
- Arena spawn 1 / spawn 2 support for each mode.
- Admins can customize and save each mode's shared default kit (items and armor) directly from the Admin GUI.
- Players can edit a personal copy of the configured default kit for their active mode; resetting restores the latest admin default.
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
- `/adpvp admin` — open the admin GUI, then choose **Mode Default Kits** to configure any mode's shared kit.
- `/adpvp kitadmin <mode>` — open a mode's shared default-kit editor directly.
- `/adpvp <mode> setspawn1` — set player-one / respawn point.
- `/adpvp <mode> setspawn2` — set player-two point.
- `/adpvp pvp <on|off>` — toggle non-match open-world PvP.
- `/adpvp selector` — give yourself a protected mode-selector item.
- `/adpvp event start <mode>` — open an event.
- `/adpvp event round` — pair registered entrants / progress the next round.
- `/adpvp event end` — close the event.
- `/advocate setspawn` — set the selector spawn.

## Advanced systems
- 30-day ranked seasons with Bronze, Silver, Gold, Diamond, Master and Champion divisions.
- Match-only seasonal ELO changes (+25 for a win, -20 for a loss), season leaderboard and recent ranked match history.
- Parties with leader invites, accept, leave and a five-player cap.
- Daily missions: five eliminations and 30 minutes online, rewarding persistent points.
- Selectable kill effects: flame, happy-villager and end-rod particles.
- Kill-streak announcements at 3, 5 and 10 eliminations.
- Profile GUI showing season rank, record and reward points.
- Advanced player data is stored separately in `plugins/AdPVP/advanced.yml`.

### Advanced commands
- `/adpvp advanced profile` — open your profile GUI.
- `/adpvp advanced season` — view the active season and reset date.
- `/adpvp advanced top` — seasonal ELO leaderboard.
- `/adpvp advanced history` — recent ranked results.
- `/adpvp advanced missions` — daily mission progress and points.
- `/adpvp advanced party create` — create a party.
- `/adpvp advanced party invite <player>` — invite a player (leader only).
- `/adpvp advanced party accept` — accept an invite.
- `/adpvp advanced party leave` — leave or disband your party.
- `/adpvp advanced cosmetic <none|flame|happy|endrod>` — choose your kill effect.

## Arena setup
1. Stand at the first arena spawn and run `/adpvp <mode> setspawn1`.
2. Stand at the second arena spawn and run `/adpvp <mode> setspawn2`.
3. Repeat for each mode you want to enable.
4. Players can then queue from the GUI or use `/adpvp <mode>`.

## Build
JDK 21 + Maven: `mvn -B clean package`

Output: `target/AdPVP.jar`

GitHub Actions is manual-trigger only. The workflow builds the jar and uploads it as the `AdPVP` artifact when manually run.
