# Bots (Paper 1.21.4, Mojang-mapped via paperweight-userdev)
Build: ./gradlew build  -> build/libs/Bots-0.1.0.jar  (needs network once to fetch Paper dev bundle)

## Commands
/bot                                    opens the click-through GUI
/bot spawn [count] [skill] [kind] [disposition] [style] [kit:<name>]
/bot remove <name|all>   /bot list   /bot clear
/bot set <name|all> <skill|gear|kit|disposition|style|walk> <value>
/bot walk [name|all] [on|off]          wander-only mode
/bot fight [on|off]                    let bots target each other
/bot camp                              build a bandit camp nearby
/bot toggle <setting>                  toggle a feature (see /bot menu -> Settings)
/bot teach start <style> ... /bot teach stop     record your own PvP movement style
/bot style <name|all> <recorded-style|none>      apply a recorded movement style

## Modern PvP styles (GUI: Spawn bots -> Style, Bot -> Style, or /bot set ... style)
- CLASSIC       sword/axe/mace/bow all-rounder
- CART_PVP      drops rails and a minecart, mounts and rams/swings as it rolls past
- XBOW_CART     rides a minecart and fires a crossbow while rolling
- INSTA_CART    spawns with minecarts, rails and wind charges; drops an instant cart when a chance appears
- MACE_PVP      wind-charge launches into falling mace smashes
- ELYTRA_MACE   glides with elytras, dives with the mace
- TRAPPER       plants two 5x5 flat-ground pressure-plate traps in loaded chunks, baits you onto them, pulls the lever to raise a cobblestone cage + cobwebs, then rushes in. Traps re-arm.

## World systems (toggles in Settings)
- Natural bot spawning: roaming bots appear near players with random dispositions, skills, gear and styles.
- Bandit camps: small fortified camps with loot chests and 2-4 bandits that hunt any visible (non-invisible) player and call their camp mates.
- Elytra roaming: roaming and stacked bots sometimes launch with wind charges and glide around the server.
- Every feature can be turned off individually in the Settings menu or config.yml.
