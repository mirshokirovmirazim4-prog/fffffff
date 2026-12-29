package dev.rift;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class KillFx implements ModInitializer {
    private final List<Scene> scenes = new ArrayList<>();
    private Config config;

    private record Pending(UUID killer, UUID victim) {}
    private final List<Pending> pending = new ArrayList<>();

    private boolean busy(UUID id) {
        return scenes.stream().anyMatch(s -> s.involves(id)) || pending.stream().anyMatch(p -> id.equals(p.victim()) || id.equals(p.killer()));
    }

    @Override
    public void onInitialize() {
        config = Config.load();

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer victim)) return true;
            // жертва внутри сцены не может умереть раньше удара
            if (busy(victim.getUUID())) { victim.setHealth(1); return false; }
            if (!config.playOnPlayerKill) return true;
            if (!(source.getEntity() instanceof ServerPlayer killer) || killer == victim || busy(killer.getUUID())) return true;
            victim.setHealth(victim.getMaxHealth());
            pending.add(new Pending(killer.getUUID(), victim.getUUID()));
            return false;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Pending p : new ArrayList<>(pending)) {
                pending.remove(p);
                ServerPlayer killer = server.getPlayerList().getPlayer(p.killer());
                ServerPlayer victim = server.getPlayerList().getPlayer(p.victim());
                if (victim == null) continue;
                Scene scene = killer == null ? null : Scene.create(config, killer, victim);
                if (scene != null) scenes.add(scene);
                else Fx.raw(server, "damage " + p.victim() + " 1000000 minecraft:generic_kill"); // мало места
            }
            for (Scene s : new ArrayList<>(scenes)) s.tick();
            scenes.removeIf(s -> s.done);
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.player.getUUID();
            for (Scene s : new ArrayList<>(scenes)) if (s.involves(id)) s.abort();
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            Scene.restoreMode(server, handler.player.getUUID()); // на случай вылета игры
            if (scenes.isEmpty()) Fx.raw(server, "kill @e[tag=killfx]");
        }));

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            scenes.forEach(Scene::abort);
            scenes.clear();
            pending.clear();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("killfx")
                        .then(Commands.literal("demo").executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            if (!config.demoEnabled || busy(player.getUUID())) return 0;
                            Scene scene = Scene.create(config, player, null);
                            if (scene == null) {
                                context.getSource().sendSuccess(() -> Component.literal("Мало места: выйди на открытую ровную площадку."), false);
                                return 0;
                            }
                            scenes.add(scene);
                            return 1;
                        }))
                        .then(Commands.literal("reload").executes(context -> {
                            config = Config.load();
                            context.getSource().sendSuccess(() -> Component.literal("Настройки перечитаны."), false);
                            return 1;
                        }))));
    }
}
