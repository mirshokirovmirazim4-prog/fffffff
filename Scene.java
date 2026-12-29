package dev.rift;

import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class Scene {
    public final UUID killerId;
    public final UUID victimId; // null в демо-режиме
    public boolean victimReleased;
    public boolean done;

    private final MinecraftServer server;
    private final Config cfg;
    private final Fx fx;
    private final Random random = new Random();
    private final Vec origin, forward, side, victimPos, bladeEnd, impactPos, victimSeat;
    private final Vec[] debrisPos, debrisVel;
    private final String killerMode, victimMode;
    private final float killerYaw, killerPitch;
    private int tick;
    private boolean cameraReleased;
    private Vec lastCamera;

    private Scene(Config cfg, ServerPlayer killer, ServerPlayer victim, Vec forward, Vec side) {
        this.cfg = cfg;
        this.server = killer.level().getServer();
        this.killerId = killer.getUUID();
        this.victimId = victim == null ? null : victim.getUUID();
        this.victimReleased = victim == null;
        this.fx = new Fx(server, killer.level().dimension().identifier().toString(),
                "kfx" + Long.toHexString(System.nanoTime() & 0xffffffL));
        this.origin = new Vec(killer.getX(), killer.getY(), killer.getZ());
        this.killerYaw = killer.getYRot();
        this.killerPitch = killer.getXRot();
        this.forward = forward;
        this.side = side;
        this.victimPos = origin.add(forward.mul(cfg.distance));
        this.bladeEnd = victimPos.add(forward.mul(cfg.bladeBehind)).add(0, 1.6, 0);
        this.impactPos = victimPos;
        this.victimSeat = victimPos.add(forward.mul(2)).add(side.mul(2)).add(0, 1.5, 0);
        this.killerMode = mode(killer);
        this.victimMode = victim == null ? null : mode(victim);
        this.debrisPos = new Vec[cfg.debris];
        this.debrisVel = new Vec[cfg.debris];
        start(killer.getScoreboardName(), victim == null ? null : victim.getScoreboardName());
    }

    /** Возвращает null, если рядом слишком мало места. */
    public static Scene create(Config cfg, ServerPlayer killer, ServerPlayer victim) {
        Vec from = new Vec(killer.getX(), killer.getY(), killer.getZ());
        Vec look;
        if (victim != null && victim.level() == killer.level()) {
            look = new Vec(victim.getX() - from.x(), 0, victim.getZ() - from.z());
        } else {
            double r = Math.toRadians(killer.getYRot());
            look = new Vec(-Math.sin(r), 0, Math.cos(r));
        }
        if (look.length() < 0.1) look = new Vec(0, 0, 1);
        Vec forward = look.norm();
        Vec side = forward.cross(Vec.UP).norm();
        ServerLevel level = killer.level();
        double end = cfg.distance + cfg.bladeBehind;
        for (double d = 0; d <= end; d += 0.5) {
            for (double h = 0.5; h <= 3.5; h += 1) {
                if (!free(level, from.add(forward.mul(d)).add(0, h, 0))) return null;
            }
        }
        for (Vec s : new Vec[]{side, side.mul(-1)}) {
            Vec middle = from.add(forward.mul(cfg.distance / 2)).add(0, 2, 0);
            boolean ok = true;
            for (double d = 0; d <= 6; d += 0.5) ok &= free(level, middle.add(s.mul(d)));
            if (ok) return new Scene(cfg, killer, victim, forward, s);
        }
        return null;
    }

    private static boolean free(ServerLevel level, Vec p) {
        BlockPos pos = BlockPos.containing(p.x(), p.y(), p.z());
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static String mode(ServerPlayer p) {
        if (p.isCreative()) return "creative";
        if (p.isSpectator()) return "spectator";
        return p.getAbilities().mayBuild ? "survival" : "adventure";
    }

    private void start(String killerName, String victimName) {
        float yaw = origin.yawTo(victimPos);
        fx.mannequin("k", killerName, origin, yaw);
        fx.mannequin("v", victimName, victimPos, yaw + 180);
        lastCamera = cameraFor(0);
        fx.camera(lastCamera);
        enterSpectator(killerId, killerMode);
        if (victimId != null) enterSpectator(victimId, victimMode);
        fx.sound("minecraft:block.beacon.deactivate", origin, 1, 0.6f);
    }

    private void enterSpectator(UUID id, String mode) {
        fx.run("tag " + id + " add killfx_gm_" + mode);
        fx.run("gamemode spectator " + id);
    }

    public static void restoreMode(MinecraftServer server, UUID id) {
        for (String m : new String[]{"survival", "creative", "adventure", "spectator"}) {
            Fx.raw(server, "execute as " + id + " if entity @s[tag=killfx_gm_" + m + "] run gamemode " + m + " @s");
            Fx.raw(server, "tag " + id + " remove killfx_gm_" + m);
        }
    }

    private static double phase(int t, int from, int to) {
        return Math.max(0, Math.min(1, (t - from) / (double) Math.max(1, to - from)));
    }

    public void tick() {
        if (done) return;
        if (!cameraReleased && server.getPlayerList().getPlayer(killerId) == null) { abort(); return; }
        if (!victimReleased && server.getPlayerList().getPlayer(victimId) == null) { abort(); return; }
        tick++;

        if (tick < cfg.throwEnd) throwPhase();
        else if (tick < cfg.rushEnd) rushPhase();
        else if (tick < cfg.warpEnd) warpPhase();
        else if (tick < cfg.catchEnd) catchPhase();
        else if (tick < cfg.chargeEnd) chargePhase();
        else if (tick < cfg.impactTick) divePhase();
        else if (tick == cfg.impactTick) impact();
        else aftermath();

        if (!cameraReleased) cameraTick();
        if (!victimReleased) {
            float y = victimSeat.yawTo(victimPos);
            fx.run(Fx.f("tp %s %.3f %.3f %.3f %.2f 20", victimId, victimSeat.x(), victimSeat.y(), victimSeat.z(), y));
        }
        if (tick == cfg.cameraEnd) releaseCamera();
        if (tick >= cfg.cleanupTick) { fx.removeAll(); done = true; }
    }

    private void throwPhase() {
        if (tick == cfg.grabEnd) {
            fx.block("blade", "minecraft:amethyst_block", origin.add(forward.mul(0.5)).add(0, 1.5, 0),
                    0.12, 0.12, 0.9, Vec.UP, -Math.toRadians(origin.yawTo(victimPos)));
            fx.sound("minecraft:item.trident.throw", origin, 1.5f, 1.3f);
        }
        if (tick <= cfg.grabEnd) return;
        Vec p = origin.add(forward.mul(0.5)).add(0, 1.5, 0).lerp(bladeEnd, phase(tick, cfg.grabEnd, cfg.throwEnd - 1));
        fx.tpEntity("blade", p);
        fx.dust(cfg.accentColor, 0.8f, p, 0.05, 4);
        // клинок проходит сквозь голову — короткое искажение
        if (p.sub(victimPos.add(0, 1.6, 0)).length() < 0.8) fx.particle("minecraft:reverse_portal", victimPos.add(0, 1.6, 0), 0.25, 0.05, 25);
    }

    private void rushPhase() {
        if (tick == cfg.throwEnd) fx.pose("k", "crouching");
        // половина скорости: замедленный рывок
        Vec p = origin.lerp(victimPos.sub(forward.mul(1.2)), phase(tick, cfg.throwEnd, cfg.rushEnd));
        fx.move("k", p, origin.yawTo(victimPos), 0);
        fx.particle("minecraft:poof", p, 0.2, 0.01, 2);
        fx.dust(cfg.mainColor, 1.2f, bladeEnd, 0.15, 3);
    }

    private void warpPhase() {
        if (tick != cfg.rushEnd) return;
        Vec from = victimPos.sub(forward.mul(1.2)).add(0, 1, 0);
        for (double h = -1; h <= 2.5; h += 0.25) fx.particle("minecraft:end_rod", from.add(0, h, 0), 0.03, 0, 1);
        for (int i = 0; i < cfg.warpStreaks; i++) {
            Vec dir = new Vec(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).norm();
            for (int j = 1; j <= 3; j++) fx.particle("minecraft:end_rod", from.add(dir.mul(j * 0.35)), 0, 0, 1);
        }
        for (int i = 0; i <= 16; i++) fx.dust(cfg.accentColor, 1.0f, from.lerp(bladeEnd, i / 16.0), 0.02, 2);
        fx.move("k", origin.add(0, -200, 0), 0, 0);
        fx.sound("minecraft:entity.enderman.teleport", from, 1.5f, 0.6f);
    }

    private Vec catchPoint() {
        return victimPos.add(forward.mul(cfg.bladeBehind)).add(0, cfg.catchHeight, 0);
    }

    private void catchPhase() {
        Vec p = catchPoint();
        if (tick == cfg.warpEnd) {
            fx.pose("k", "standing");
            fx.tpEntity("blade", p.add(0, 1.3, 0));
            fx.sound("minecraft:item.trident.return", p, 1.5f, 1.6f);
            fx.particle("minecraft:electric_spark", p.add(0, 1.3, 0), 0.2, 0.4, 30);
        }
        fx.move("k", p, p.yawTo(victimPos), p.pitchTo(victimPos));
    }

    private Vec corePos(Vec body) {
        return body.add(forward.mul(-0.2)).add(side.mul(0.45)).add(0, 2.2, 0);
    }

    private void chargePhase() {
        Vec body = catchPoint();
        Vec core = corePos(body);
        double k = phase(tick, cfg.catchEnd, cfg.chargeEnd - 1);
        double size = (0.05 + (cfg.coreMaxRadius - 0.05) * k) * 1.4;
        double spin = tick / 20.0 * 3 * Math.PI * 2;
        if (tick == cfg.catchEnd) {
            fx.remove("blade");
            fx.block("core", "minecraft:ochre_froglight", core, size * 0.6, size * 0.6, size * 0.6, Vec.UP, 0);
            fx.block("shellA", "minecraft:purple_stained_glass", core, size, size, size, new Vec(1, 1, 0), 0);
            fx.block("shellB", "minecraft:magenta_stained_glass", core, size, size, size, new Vec(0, 1, 1), 0.8);
            fx.sound("minecraft:entity.warden.sonic_charge", core, 1, 1.5f);
        } else {
            fx.reshape("core", size * 0.6, size * 0.6, size * 0.6, Vec.UP, spin);
            fx.reshape("shellA", size, size, size, new Vec(1, 1, 0), spin);
            fx.reshape("shellB", size, size, size, new Vec(0, 1, 1), -spin);
        }
        int perTick = Math.max(1, cfg.coreParticles / 4);
        for (int i = 0; i < perTick; i++) {
            double a = spin + i * Math.PI * 2 / perTick;
            double r = 1.4 - ((tick + i) % 8) * 0.15;
            fx.dust(i % 2 == 0 ? cfg.mainColor : cfg.accentColor, 0.7f,
                    core.add(Math.cos(a) * r, Math.sin(a * 1.7) * r * 0.5, Math.sin(a) * r), 0, 1);
        }
    }

    private void divePhase() {
        double k = phase(tick, cfg.chargeEnd - 1, cfg.impactTick);
        Vec body = catchPoint().lerp(impactPos.add(forward.mul(0.6)).add(0, 0.4, 0), k * k);
        if (tick == cfg.chargeEnd) fx.pose("k", "fall_flying");
        fx.move("k", body, body.yawTo(victimPos), 60);
        Vec core = corePos(catchPoint()).lerp(impactPos.add(0, 0.8, 0), k * k);
        for (String n : new String[]{"core", "shellA", "shellB"}) fx.tpEntity(n, core);
        fx.particle("minecraft:end_rod", core, 0.15, 0.02, 8);
        if (tick == cfg.impactTick - 2) overlay("\uE001");
    }

    private void impact() {
        Vec c = impactPos;
        for (String n : new String[]{"core", "shellA", "shellB"}) fx.remove(n);
        clearOverlay();
        fx.pose("v", "sleeping");
        fx.move("v", c.add(0, -0.15, 0), origin.yawTo(victimPos) + 180, 0);
        fx.pose("k", "crouching");
        fx.move("k", c.add(forward.mul(1.4)), c.add(forward.mul(1.4)).yawTo(c), 30);
        fx.particle("minecraft:explosion_emitter", c.add(0, 1, 0), 0, 0, 1);
        fx.particle("minecraft:end_rod", c.add(0, 0.8, 0), 0.3, 0.8, 80);
        fx.sound("minecraft:entity.generic.explode", c, 3, 0.6f);
        fx.sound("minecraft:entity.warden.sonic_boom", c, 2, 0.7f);
        for (int i = 0; i < cfg.rays; i++) {
            double a = i * Math.PI * 2 / cfg.rays;
            for (int j = 1; j <= 3; j++) {
                double r = j * 1.1 + random.nextDouble() * 0.4;
                fx.dust(i % 3 == 0 ? cfg.accentColor : cfg.mainColor, 1.5f,
                        c.add(Math.cos(a) * r, 0.3 + j * 0.15 * (i % 4), Math.sin(a) * r), 0, 1);
            }
        }
        // кратер: временные тёмные плиты поверх земли
        for (double x = -cfg.craterRadius; x <= cfg.craterRadius; x += 1) {
            for (double z = -cfg.craterRadius; z <= cfg.craterRadius; z += 1) {
                if (Math.hypot(x, z) > cfg.craterRadius) continue;
                fx.block("rock", Math.hypot(x, z) < 1.5 ? "minecraft:blackstone" : "minecraft:coarse_dirt",
                        c.add(x, 0.02 + random.nextDouble() * 0.03, z), 1, 0.05 + Math.hypot(x, z) * 0.04, 1,
                        Vec.UP, random.nextDouble() * 0.5);
            }
        }
        for (int i = 0; i < cfg.spikes; i++) {
            double a = i * Math.PI * 2 / cfg.spikes;
            Vec out = new Vec(Math.cos(a), 0, Math.sin(a));
            double h = 0.9 + random.nextDouble() * 1.1;
            fx.block("rock", "minecraft:cobbled_deepslate", c.add(out.mul(cfg.craterRadius)).add(0, h * 0.4, 0),
                    0.45, h, 0.45, Vec.UP.cross(out), 0.45);
        }
        for (int i = 0; i < cfg.debris; i++) {
            double a = random.nextDouble() * Math.PI * 2, v = 0.08 + random.nextDouble() * 0.2;
            debrisPos[i] = c.add(Math.cos(a) * 0.6, 0.3, Math.sin(a) * 0.6);
            debrisVel[i] = new Vec(Math.cos(a) * v, 0.25 + random.nextDouble() * 0.35, Math.sin(a) * v);
            double s = 0.1 + random.nextDouble() * 0.2;
            fx.block("d" + i, "minecraft:stone", debrisPos[i], s, s, s,
                    new Vec(random.nextDouble(), random.nextDouble(), 1), random.nextDouble() * 3);
        }
        // осколок клинка, оставшийся в кратере (наклон 30°)
        fx.block("shard", "minecraft:amethyst_block", c.add(side.mul(0.8)).add(0, 0.45, 0),
                0.18, 1.0, 0.18, forward, Math.toRadians(30));
        killVictim();
    }

    private void killVictim() {
        if (victimReleased) return;
        victimReleased = true;
        restoreMode(server, victimId);
        fx.run(Fx.f("tp %s %.3f %.3f %.3f", victimId, victimPos.x(), victimPos.y(), victimPos.z()));
        fx.run("damage " + victimId + " 1000000 minecraft:player_attack by " + killerId);
    }

    private void aftermath() {
        int t = tick - cfg.impactTick;
        // кольца ударной волны
        for (int ring = 0; ring < 2; ring++) {
            int age = t - ring * 4;
            if (age <= 0 || age > 10) continue;
            double r = cfg.waveRadius * age / 10.0;
            for (int i = 0; i < 40; i++) {
                double a = i * Math.PI / 20;
                fx.particle("minecraft:cloud", impactPos.add(Math.cos(a) * r, 0.2, Math.sin(a) * r), 0, 0, 1);
            }
        }
        // обломки: гравитация, в финале замедление вдвое
        if (t % 2 == 0) {
            double slow = tick >= cfg.finalStart ? 0.5 : 1;
            for (int i = 0; i < cfg.debris; i++) {
                if (debrisPos[i] == null || debrisPos[i].y() <= impactPos.y() + 0.1) continue;
                debrisVel[i] = debrisVel[i].add(0, -0.08 * slow, 0);
                Vec next = debrisPos[i].add(debrisVel[i].mul(2 * slow));
                if (next.y() < impactPos.y() + 0.1) next = new Vec(next.x(), impactPos.y() + 0.1, next.z());
                debrisPos[i] = next;
                fx.tpEntity("d" + i, next);
            }
        }
        if (t % 3 == 0) {
            fx.dust(cfg.mainColor, 2.0f, impactPos.add(0, 0.3, 0), 1.2, 8);
            fx.particle("minecraft:witch", impactPos.add(0, 0.5, 0), 1.5, 0, 4);
        }
        if (tick == cfg.finalStart) {
            fx.pose("k", "standing");
            fx.sound("minecraft:block.stone.break", impactPos, 1.5f, 0.6f);
        }
    }

    private Vec cameraFor(int t) {
        Vec middle = origin.add(forward.mul(cfg.distance / 2)).add(0, 1.6, 0);
        if (t < cfg.warpEnd) return middle.add(side.mul(5 - phase(t, 0, cfg.warpEnd))).sub(forward.mul(0.5));
        if (t < cfg.chargeEnd) return catchPoint().add(forward.mul(1.8)).add(side.mul(1.3)).add(0, 2.6, 0);
        if (t < cfg.finalStart) return middle.add(side.mul(6)).add(0, 1.2, 0);
        Vec far = impactPos.add(side.mul(3.5)).add(0, 2.5, 0);
        return far.lerp(impactPos.add(side.mul(2.0)).add(0, 1.3, 0), phase(t, cfg.finalStart, cfg.cameraEnd));
    }

    private Vec target() {
        if (tick < cfg.warpEnd) return victimPos.lerp(origin, 0.4).add(0, 1.3, 0);
        if (tick < cfg.impactTick) return victimPos.add(forward.mul(cfg.bladeBehind / 2)).add(0, 2, 0);
        return impactPos.add(0, 0.5, 0);
    }

    private void cameraTick() {
        Vec p = cameraFor(tick);
        double age = tick - cfg.impactTick;
        if (age >= 0 && age < 12) {
            double k = cfg.shakeStrength * (1 - age / 12);
            p = p.add(random.nextGaussian() * k * 0.5, random.nextGaussian() * k * 0.5, random.nextGaussian() * k * 0.5);
        }
        lastCamera = p;
        Vec look = target();
        fx.move("cam", p, p.yawTo(look), p.pitchTo(look));
        if (tick == 1 || tick % 5 == 0) fx.run("spectate " + fx.sel("cam") + " " + killerId);
        boolean black = tick >= cfg.impactTick - 2 && tick < cfg.impactTick;
        if (!black && tick % 4 == 0 && tick < cfg.finalStart) overlay("\uE000");
    }

    private void overlay(String glyph) {
        if (!cfg.screenFilters || cameraReleased) return;
        fx.run("title " + killerId + " times 0 10 2");
        fx.run("title " + killerId + " title {text:\"" + glyph + "\",font:\"killfx:screen\",shadow_color:0}");
    }

    private void clearOverlay() {
        fx.run("title " + killerId + " clear");
    }

    private void releaseCamera() {
        if (cameraReleased) return;
        cameraReleased = true;
        clearOverlay();
        fx.run("execute as " + killerId + " run spectate");
        fx.run(Fx.f("tp %s %.3f %.3f %.3f %.2f %.2f", killerId, origin.x(), origin.y(), origin.z(), killerYaw, killerPitch));
        restoreMode(server, killerId);
        fx.remove("cam");
    }

    public void abort() {
        if (done) return;
        releaseCamera();
        killVictim();
        fx.removeAll();
        done = true;
    }

    public boolean involves(UUID id) {
        return !done && ((killerId.equals(id) && !cameraReleased) || (id.equals(victimId) && !victimReleased));
    }
}
