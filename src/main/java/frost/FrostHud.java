package frost;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;

public class FrostHud implements ClientModInitializer {
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("frosthud-rekord.txt");
    private int combo, record;
    private long comboAt, killAt, hitAt;
    private double peakY;
    private LivingEntity target;

    @Override
    public void onInitializeClient() {
        try { record = Integer.parseInt(Files.readString(file).trim()); } catch (Exception ignored) { }

        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && entity instanceof LivingEntity living && living.isAlive()) {
                target = living;
                hitAt = System.currentTimeMillis();
                // Mace-Smash: Mace in der Hand und mehr als 1,5 Bloecke gefallen
                if (player.getMainHandItem().is(Items.MACE) && !player.onGround() && peakY - player.getY() > 1.5) {
                    combo++;
                    comboAt = hitAt;
                    peakY = player.getY();
                    if (combo > record) {
                        record = combo;
                        try { Files.writeString(file, "" + record); } catch (Exception ignored) { }
                    }
                }
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            LocalPlayer p = mc.player;
            if (p == null) { combo = 0; target = null; return; }
            if (p.onGround() || p.isInWater()) { combo = 0; peakY = p.getY(); }
            else peakY = Math.max(peakY, p.getY());
            if (target != null && System.currentTimeMillis() - hitAt < 5000 && target.isDeadOrDying()) {
                killAt = System.currentTimeMillis();
                target = null;
            }
        });

        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("frosthud", "hud"), (g, delta) -> draw(g));
    }

    private void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        int w = g.guiWidth(), h = g.guiHeight();
        long now = System.currentTimeMillis();

        // Eckiger Rahmen um das Crosshair, wenn ein Gegner in Reichweite ist
        if (mc.hitResult instanceof EntityHitResult r && r.getEntity() instanceof LivingEntity e && e.isAlive()) {
            int cx = w / 2, cy = h / 2;
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sy = -1; sy <= 1; sy += 2) {
                    int x = cx + sx * 8, y = cy + sy * 8;
                    g.fill(Math.min(x, x - sx * 4), y, Math.max(x, x - sx * 4) + 1, y + 1, 0xFF55DDFF);
                    g.fill(x, Math.min(y, y - sy * 4), x + 1, Math.max(y, y - sy * 4) + 1, 0xFF55DDFF);
                }
        }

        // Mace-Combo oben rechts mit Pop-Animation
        if (combo > 0) {
            String s = (combo < 3 ? "Mace Hit " : "Mace Combo ") + combo + "x";
            float scale = 1.2f + Math.max(0f, 1f - (now - comboAt) / 250f) * 0.6f;
            g.pose().pushMatrix();
            g.pose().translate(w - 8, 60);
            g.pose().scale(scale, scale);
            g.text(mc.font, s, -mc.font.width(s), 0, combo < 3 ? 0xFF55DDFF : 0xFFFFAA00);
            g.pose().popMatrix();
        }
        String rec = "Rekord: " + record;
        g.text(mc.font, rec, w - 8 - mc.font.width(rec), 80, 0xFFAAAAAA);

        if (now - killAt < 1500) g.text(mc.font, "KILL", 10, 10, 0xFFFF3333);

        // Haltbarkeit rechts neben der Hotbar
        int y = h - 10;
        EquipmentSlot[] slots = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST,
                EquipmentSlot.HEAD, EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND};
        String[] names = {"Schuhe", "Hose", "Brust", "Helm", "Zweithand", "Hand"};
        for (int i = 0; i < slots.length; i++) {
            ItemStack st = p.getItemBySlot(slots[i]);
            if (!st.isDamageableItem()) continue;
            int pct = 100 * (st.getMaxDamage() - st.getDamageValue()) / st.getMaxDamage();
            String s = names[i] + " " + pct + "%" + (pct <= 15 ? " !" : "");
            g.text(mc.font, s, w / 2 + 98, y, pct <= 15 ? 0xFFFF3333 : 0xFFFFFFFF);
            y -= 10;
        }

        // Zaehler, Effekte und Schild-Sperre links
        int ly = h / 2 - 40;
        ly = count(g, p, Items.TOTEM_OF_UNDYING, "Totems", ly);
        ly = count(g, p, Items.ARROW, "Pfeile", ly);
        ly = count(g, p, Items.WIND_CHARGE, "Windladungen", ly);
        ly = count(g, p, Items.ENDER_PEARL, "Perlen", ly);
        for (MobEffectInstance ef : p.getActiveEffects()) {
            String time = ef.isInfiniteDuration() ? "--"
                    : ef.getDuration() / 1200 + ":" + String.format("%02d", ef.getDuration() / 20 % 60);
            g.text(mc.font, Component.translatable(ef.getDescriptionId()).getString() + " " + time, 6, ly, 0xFFCCEEFF);
            ly += 10;
        }
        float cd = p.getCooldowns().getCooldownPercent(new ItemStack(Items.SHIELD), 0f);
        if (cd > 0) {
            g.text(mc.font, "Schild gesperrt", w / 2 - 40, h / 2 + 24, 0xFFFF5555);
            g.fill(w / 2 - 25, h / 2 + 35, w / 2 - 25 + (int) (50 * cd), h / 2 + 37, 0xFFFF5555);
        }
    }

    private int count(GuiGraphicsExtractor g, LocalPlayer p, Item item, String name, int y) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (st.is(item)) n += st.getCount();
        }
        if (n == 0) return y;
        g.text(Minecraft.getInstance().font, name + ": " + n, 6, y, 0xFFFFFFFF);
        return y + 10;
    }
}
