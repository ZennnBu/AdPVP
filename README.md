# AdPVP

Paper 1.21.11 multi-mode PvP gamemode plugin for Java 21.

## Modes
Axe PvP, Sword PvP, Crystal PvP, UHC, Boxing, Mace PvP and Spear PvP.

## Features in the current implementation
- Black GUI with white and gold accents.
- Player mode selector GUI.
- Admin GUI with selector-spawn management.
- Per-mode spawn 1 and spawn 2 storage.
- Separate per-player kit editor for every mode, with save and reset.
- Survival inventory, armor, offhand, ender chest, XP, game mode and return location snapshot before entering a mode.
- Mode death clears drops and returns the player to the mode spawn with the selector item.
- Selecting a mode equips that player's saved kit.
- Player snapshots and kits are persisted in players.yml.
- No worlds are generated automatically; configured spawns must be in existing worlds.

## Commands
- `/adpvp gui` — open mode selector.
- `/adpvp admin` — open admin GUI (OP / adpvp.admin).
- `/adpvp <mode> setspawn1` — set mode respawn / player-one spawn.
- `/adpvp <mode> setspawn2` — set player-two spawn.
- `/adpvp kit` — open your active mode's kit editor.
- `/adpvp kit save` — save your active mode kit.
- `/adpvp kit reset` — clear your saved active mode kit.
- `/adpvp leave` — restore your Survival snapshot.
- `/advocate setspawn` — set the selector spawn.

## Build
JDK 21 + Maven: `mvn -B clean package`
Output: `target/AdPVP.jar`

GitHub Actions is manual-trigger only. Use Actions → AdPVP Build → Run workflow when ready to build.
