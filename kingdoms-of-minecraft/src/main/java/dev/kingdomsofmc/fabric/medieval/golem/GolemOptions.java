package dev.kingdomsofmc.fabric.medieval.golem;

import com.google.gson.JsonObject;

public record GolemOptions(
        boolean enabled,
        double maxHealth, double armor, double armorToughness, double attackDamage,
        double knockbackResistance, double detectionRange, double movementSpeed,
        boolean earthquakeEnabled, boolean ironChargeEnabled, boolean guardianModeEnabled,
        int retreatHealthPercent, boolean autoRepairEnabled, double repairHealthPerIronIngot,
        int repairIntervalSeconds, int returnToCombatHealthPercent, boolean repairRequiresResources,
        boolean allowSkillBlockDestruction, boolean friendlyFire) {

    public GolemOptions {
        check("maxHealth", maxHealth, 1, 1_024);
        check("armor", armor, 0, 30);
        check("armorToughness", armorToughness, 0, 20);
        check("attackDamage", attackDamage, 1, 200);
        check("knockbackResistance", knockbackResistance, 0, 1);
        check("detectionRange", detectionRange, 8, 64);
        check("movementSpeed", movementSpeed, 0.1, 0.6);
        check("retreatHealthPercent", retreatHealthPercent, 5, 55);
        check("returnToCombatHealthPercent", returnToCombatHealthPercent, retreatHealthPercent + 10, 100);
        check("repairHealthPerIronIngot", repairHealthPerIronIngot, 1, 100);
        check("repairIntervalSeconds", repairIntervalSeconds, 1, 20);
    }

    public static GolemOptions defaults() {
        return new GolemOptions(true, 300, 20, 8, 26, 1, 40, 0.29,
                true, true, true, 25, true, 25, 2, 90, true, false, false);
    }

    public static JsonObject defaultsJson() {
        GolemOptions value = defaults();
        JsonObject json = new JsonObject();
        json.addProperty("enabled", value.enabled());
        json.addProperty("maxHealth", value.maxHealth());
        json.addProperty("armor", value.armor());
        json.addProperty("armorToughness", value.armorToughness());
        json.addProperty("attackDamage", value.attackDamage());
        json.addProperty("knockbackResistance", value.knockbackResistance());
        json.addProperty("detectionRange", value.detectionRange());
        json.addProperty("movementSpeed", value.movementSpeed());
        json.addProperty("earthquakeEnabled", value.earthquakeEnabled());
        json.addProperty("ironChargeEnabled", value.ironChargeEnabled());
        json.addProperty("guardianModeEnabled", value.guardianModeEnabled());
        json.addProperty("retreatHealthPercent", value.retreatHealthPercent());
        json.addProperty("autoRepairEnabled", value.autoRepairEnabled());
        json.addProperty("repairHealthPerIronIngot", value.repairHealthPerIronIngot());
        json.addProperty("repairIntervalSeconds", value.repairIntervalSeconds());
        json.addProperty("returnToCombatHealthPercent", value.returnToCombatHealthPercent());
        json.addProperty("repairRequiresResources", value.repairRequiresResources());
        json.addProperty("allowSkillBlockDestruction", value.allowSkillBlockDestruction());
        json.addProperty("friendlyFire", value.friendlyFire());
        return json;
    }

    public static GolemOptions fromJson(JsonObject json) {
        GolemOptions d = defaults();
        return new GolemOptions(
                bool(json, "enabled", d.enabled()), number(json, "maxHealth", d.maxHealth()),
                number(json, "armor", d.armor()), number(json, "armorToughness", d.armorToughness()),
                number(json, "attackDamage", d.attackDamage()), number(json, "knockbackResistance", d.knockbackResistance()),
                number(json, "detectionRange", d.detectionRange()), number(json, "movementSpeed", d.movementSpeed()),
                bool(json, "earthquakeEnabled", d.earthquakeEnabled()), bool(json, "ironChargeEnabled", d.ironChargeEnabled()),
                bool(json, "guardianModeEnabled", d.guardianModeEnabled()), integer(json, "retreatHealthPercent", d.retreatHealthPercent()),
                bool(json, "autoRepairEnabled", d.autoRepairEnabled()), number(json, "repairHealthPerIronIngot", d.repairHealthPerIronIngot()),
                integer(json, "repairIntervalSeconds", d.repairIntervalSeconds()),
                integer(json, "returnToCombatHealthPercent", d.returnToCombatHealthPercent()),
                bool(json, "repairRequiresResources", d.repairRequiresResources()),
                bool(json, "allowSkillBlockDestruction", d.allowSkillBlockDestruction()), bool(json, "friendlyFire", d.friendlyFire()));
    }

    private static void check(String key, double value, double minimum, double maximum) {
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            throw new IllegalArgumentException(key + " must be within " + minimum + "–" + maximum);
        }
    }

    private static double number(JsonObject json, String key, double fallback) {
        if (!json.has(key)) {
            return fallback;
        }
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isNumber()) {
            throw new IllegalArgumentException(key + " must be numeric");
        }
        return json.get(key).getAsDouble();
    }

    private static int integer(JsonObject json, String key, int fallback) {
        double value = number(json, key, fallback);
        if (value != (int) value) {
            throw new IllegalArgumentException(key + " must be a whole number");
        }
        return (int) value;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        if (!json.has(key)) {
            return fallback;
        }
        if (!json.get(key).isJsonPrimitive() || !json.getAsJsonPrimitive(key).isBoolean()) {
            throw new IllegalArgumentException(key + " must be true or false");
        }
        return json.get(key).getAsBoolean();
    }
}
