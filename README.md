# Soulbound

Soulbound is a Paper 1.21.11 PvP progression plugin built around souls, risk, and comeback mechanics.

## Requirements
- Paper 1.21.11
- Java 21

## Build
Run `mvn clean package`. The plugin JAR is created at `target/soulbound-1.0.0.jar`.

## Install
1. Place the JAR in the server's `plugins` folder.
2. Start the server to generate `plugins/Soulbound/config.yml`.
3. Stop the server and adjust the configuration if needed.
4. Start the server again.

## Player commands
- `/souls` — open the passive selection menu.
- `/souls info` — show your soul count, selected passives, and Last Stand status.
- `/souls top` — show the top 10 players by souls.

## Admin commands
- `/souladmin set <player> <amount>`
- `/souladmin add <player> <amount>`
- `/souladmin reset <player>`

Requires the `soulbound.admin` permission (operators by default).

## Default rules
- New players start with 3 souls; the default maximum is 8 and the minimum is 1.
- A PvP death removes one soul from the victim and transfers a soul reward to the killer, subject to anti-farm and soul-lock rules.
- A PvE death destroys one soul.
- Losing souls removes the most recently selected passive first.
- Reaching 1 soul starts a 24-hour Last Stand. A successful kill can trigger the comeback/revenge reward; expiry removes all selected passives and applies a penalty.
- The player with the most souls is periodically announced as the target, with their world and coordinates; soul particles mark the target in-world.
- Protection after joining/respawning, a post-death soul lock, repeat-kill limits, inactivity decay, low-soul comeback effects, and a configurable safe spawn zone are included.

## Passive abilities
The current selectable passive set is:
- Lifesteal
- Thorns
- Second Wind
- Bleed
- Dash
- Double Jump
- Tracker
- Death Mark
- Execute
- King Hunter
- Dodge
- Frenzy
- Blood Pact
- Bonus Steal

Passive slots unlock as souls are gained above the starting 3. Each passive has its own trigger and/or cooldown; balance values are in `config.yml`.

## Configuration notes
- By default, the safe zone is centered on the world's actual spawn point. Set `safe-spawn.use-world-spawn: false` to use the configured `x` and `z` coordinates instead.
- The default target announcement interval is 30 seconds.
- Soul decay is enabled by default after 3 days without a kill; tune or disable it in `config.yml`.

## Testing status
The GitHub Actions build verifies that the project compiles and packages. It does not replace in-game testing on the exact Paper server build and configuration you use.
