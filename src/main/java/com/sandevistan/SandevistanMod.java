package com.sandevistan;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class SandevistanMod implements ModInitializer {
    public static final String MOD_ID = "sandevistan";

    // всё в тиках (20 тиков = 1 секунда)
    static final int DURATION = 200;   // 10 сек работы
    static final int COOLDOWN = 600;   // 30 сек остывания
    static final int RADIUS = 20;      // радиус "замедления времени"

    private static final Map<UUID, State> STATES = new HashMap<>();

    static class State {
        int active;
        int cooldown;
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(ActivatePayload.ID, ActivatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ActivatePayload.ID,
                (payload, context) -> toggle(context.player()));

        ServerTickEvents.END_SERVER_TICK.register(this::tick);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                STATES.remove(handler.player.getUuid()));
    }

    private static void toggle(ServerPlayerEntity p) {
        State s = STATES.computeIfAbsent(p.getUuid(), k -> new State());

        if (s.active > 0) {
            stop(p, s);
            return;
        }
        if (s.cooldown > 0) {
            p.sendMessage(Text.translatable("msg.sandevistan.cooldown", s.cooldown / 20), true);
            return;
        }

        s.active = DURATION;
        applyBuffs(p, DURATION);
        p.getServerWorld().playSound(null, p.getBlockPos(),
                SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.0f, 1.8f);
        p.sendMessage(Text.translatable("msg.sandevistan.on"), true);
    }

    private static void applyBuffs(ServerPlayerEntity p, int ticks) {
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, ticks, 5, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE, ticks, 4, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, ticks, 2, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, ticks, 1, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, ticks, 1, false, false, true));
    }

    private static void stop(ServerPlayerEntity p, State s) {
        s.active = 0;
        s.cooldown = COOLDOWN;

        p.removeStatusEffect(StatusEffects.SPEED);
        p.removeStatusEffect(StatusEffects.HASTE);
        p.removeStatusEffect(StatusEffects.STRENGTH);
        p.removeStatusEffect(StatusEffects.JUMP_BOOST);
        p.removeStatusEffect(StatusEffects.RESISTANCE);

        // откат: перегрев
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 80, 1, false, false, true));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 100, 0, false, false, true));

        p.getServerWorld().playSound(null, p.getBlockPos(),
                SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 1.0f, 1.5f);
        p.sendMessage(Text.translatable("msg.sandevistan.off"), true);
    }

    private void tick(MinecraftServer server) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            State s = STATES.get(p.getUuid());
            if (s == null) continue;

            if (s.active > 0) {
                s.active--;
                ServerWorld w = p.getServerWorld();

                // "замедление времени": всех живых вокруг почти замораживаем
                Box box = p.getBoundingBox().expand(RADIUS);
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, box,
                        x -> x != p && x.isAlive() && !(x instanceof PlayerEntity))) {
                    e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 5, 6, false, false));
                }

                // шлейф
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.0, p.getZ(),
                        6, 0.3, 0.6, 0.3, 0.15);
                w.spawnParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0, p.getZ(),
                        2, 0.2, 0.5, 0.2, 0.02);

                if (s.active % 20 == 0 && s.active > 0) {
                    p.sendMessage(Text.translatable("msg.sandevistan.left", s.active / 20), true);
                }
                if (s.active == 0) {
                    stop(p, s);
                }
            } else if (s.cooldown > 0) {
                s.cooldown--;
            }
        }
    }
}
