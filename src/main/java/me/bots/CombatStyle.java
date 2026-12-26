package me.bots;

import org.bukkit.Material;

/** Modern PvP styles a bot can specialise in. CLASSIC is the original all-rounder behaviour. */
public enum CombatStyle {
    CLASSIC("Classic", "Sword/axe/mace/bow PvP with the usual movement", Material.IRON_SWORD),
    CART_PVP("Cart PvP", "Fights from a minecart, ramming and swinging as it rolls past", Material.MINECART),
    XBOW_CART("X-bow cart", "Rides a minecart and fires a charged crossbow at you", Material.CROSSBOW),
    INSTA_CART("Insta carts", "Carries rails and minecarts, drops an instant cart when a chance appears", Material.RAIL),
    MACE_PVP("Mace PvP", "Wind-charge launches into falling mace smashes", Material.MACE),
    ELYTRA_MACE("Elytra mace", "Glides with elytras, wind-charge boosts and dives with the mace", Material.ELYTRA),
    TRAPPER("Trapper", "Plants 5x5 ground traps, baits you onto them and pulls the lever", Material.STONE_PRESSURE_PLATE);

    public final String label, desc;
    public final Material icon;
    CombatStyle(String label, String desc, Material icon) { this.label = label; this.desc = desc; this.icon = icon; }

    public static CombatStyle random(java.util.Random r) {
        double x = r.nextDouble();
        return x < 0.38 ? CLASSIC
                : x < 0.50 ? CART_PVP
                : x < 0.61 ? XBOW_CART
                : x < 0.72 ? INSTA_CART
                : x < 0.83 ? MACE_PVP
                : x < 0.92 ? ELYTRA_MACE
                : TRAPPER;
    }
    /** A style suited to well-equipped roaming bandits and stacked bots. */
    public static CombatStyle randomModern(java.util.Random r) {
        CombatStyle s = random(r);
        return s == CLASSIC ? randomModern0(r) : s;
    }
    private static CombatStyle randomModern0(java.util.Random r) {
        return switch (r.nextInt(6)) {
            case 0 -> CART_PVP; case 1 -> XBOW_CART; case 2 -> INSTA_CART;
            case 3 -> MACE_PVP; case 4 -> ELYTRA_MACE; default -> TRAPPER;
        };
    }
    public boolean isCart() { return this == CART_PVP || this == XBOW_CART || this == INSTA_CART; }
    public boolean isMace() { return this == MACE_PVP || this == ELYTRA_MACE; }
    public boolean isTrapper() { return this == TRAPPER; }
    public boolean usesElytra() { return this == ELYTRA_MACE; }
}
