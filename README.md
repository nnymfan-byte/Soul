# Soulbound

A Paper plugin for a competitive PvP SMP where players fight over souls.

## Build
- Java 21
- Maven
- Paper API 1.21.11

Run `mvn clean package`. The plugin jar is created in `target/soulbound-1.0.0.jar`.

## Install
1. Build the project.
2. Put the jar in the server's `plugins` folder.
3. Start the server once to generate `config.yml`.
4. Restart after editing configuration.

## Commands
- `/souls` — open the passive selection menu.
- `/souls info` — show your soul count, bonuses, and Last Stand timer.
- `/souls top` — show the soul leaderboard.
- `/souladmin set <player> <amount>`
- `/souladmin add <player> <amount>`
- `/souladmin reset <player>`

## V1 rules
- Players start with 3 souls; the default cap is 8.
- PvP deaths transfer a soul to the killer. PvE deaths destroy one.
- A player cannot be reduced below 1 soul.
- Reaching 1 soul triggers a 24-hour Last Stand.
- Passive choices are unlocked as soul count rises; the most recently selected passive is removed first when a soul is lost.
- The leading soul holder is marked with particles and has their coordinates announced periodically.
- Includes repeat-kill protection, respawn protection, a post-death soul lock, inactivity decay, and admin management.

Gameplay values can be changed in `plugins/Soulbound/config.yml`.

## Important V1 notes
This is the first playable foundation. The passive menu currently contains the V1 set of selectable passives; some advanced passives (for example, tracker/death-mark and double-jump) are menu entries reserved for their next implementation pass. Last Stand expiry applies a weakness/slowness penalty and clears passives; the soul floor remains 1.
