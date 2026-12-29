package dev.rift;

import java.util.Locale;
import net.minecraft.server.MinecraftServer;

/** Все эффекты делаются обычными командами игры: их видят все, мир не меняется. */
public final class Fx {
    private final MinecraftServer server;
    private final String dim;
    public final String tag;

    public Fx(MinecraftServer server, String dim, String tag) {
        this.server = server;
        this.dim = dim;
        this.tag = tag;
    }

    public static void raw(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    public static String f(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    public void run(String command) {
        raw(server, "execute in " + dim + " run " + command);
    }

    public String sel(String name) {
        return "@e[tag=" + tag + "_" + name + ",limit=1]";
    }

    private String tags(String name) {
        return "Tags:[\"killfx\",\"" + tag + "\",\"" + tag + "_" + name + "\"]";
    }

    public void particle(String type, Vec p, double spread, double speed, int count) {
        run(f("particle %s %.3f %.3f %.3f %.3f %.3f %.3f %.3f %d force @a",
                type, p.x(), p.y(), p.z(), spread, spread, spread, speed, count));
    }

    public void dust(float[] c, float size, Vec p, double spread, int count) {
        particle(f("minecraft:dust{color:[%.3f,%.3f,%.3f],scale:%.2f}", c[0], c[1], c[2], size), p, spread, 0, count);
    }

    public void sound(String id, Vec p, float volume, float pitch) {
        run(f("playsound %s player @a %.2f %.2f %.2f %.2f %.2f", id, p.x(), p.y(), p.z(), volume, pitch));
    }

    public void mannequin(String name, String skin, Vec p, float yaw) {
        String profile = skin == null ? "" : "profile:{name:\"" + skin + "\"},";
        run(f("summon minecraft:mannequin %.3f %.3f %.3f {%s%s,immovable:true,NoGravity:1b,Invulnerable:1b,hide_description:true,Rotation:[%.1ff,0f]}",
                p.x(), p.y(), p.z(), profile, tags(name), yaw));
    }

    public void pose(String name, String pose) {
        run("data merge entity " + sel(name) + " {pose:\"" + pose + "\"}");
    }

    public void move(String name, Vec p, float yaw, float pitch) {
        run(f("tp %s %.3f %.3f %.3f %.2f %.2f", sel(name), p.x(), p.y(), p.z(), yaw, pitch));
    }

    public void camera(Vec p) {
        run(f("summon minecraft:item_display %.3f %.3f %.3f {%s,teleport_duration:2}", p.x(), p.y(), p.z(), tags("cam")));
    }

    /** Повёрнутый блок с центром в точке p. axis — ось поворота, angle — радианы. */
    private static String transform(double sx, double sy, double sz, Vec axis, double angle) {
        Vec a = axis.norm();
        double s = Math.sin(angle / 2), w = Math.cos(angle / 2);
        Vec q = a.mul(s);
        Vec half = new Vec(sx / 2, sy / 2, sz / 2);
        Vec t = q.cross(half).mul(2);
        Vec rotated = half.add(t.mul(w)).add(q.cross(t));
        return f("transformation:{translation:[%.4ff,%.4ff,%.4ff],left_rotation:[%.4ff,%.4ff,%.4ff,%.4ff],"
                        + "scale:[%.4ff,%.4ff,%.4ff],right_rotation:[0f,0f,0f,1f]}",
                -rotated.x(), -rotated.y(), -rotated.z(), q.x(), q.y(), q.z(), w, sx, sy, sz);
    }

    public void block(String name, String block, Vec p, double sx, double sy, double sz, Vec axis, double angle) {
        run(f("summon minecraft:block_display %.3f %.3f %.3f {%s,block_state:{Name:\"%s\"},brightness:{sky:15,block:15},"
                        + "teleport_duration:2,interpolation_duration:2,%s}",
                p.x(), p.y(), p.z(), tags(name), block, transform(sx, sy, sz, axis, angle)));
    }

    public void reshape(String name, double sx, double sy, double sz, Vec axis, double angle) {
        run("data merge entity " + sel(name) + " {start_interpolation:0,interpolation_duration:2,"
                + transform(sx, sy, sz, axis, angle) + "}");
    }

    public void tpEntity(String name, Vec p) {
        run(f("tp %s %.3f %.3f %.3f", sel(name), p.x(), p.y(), p.z()));
    }

    public void remove(String name) {
        run("kill @e[tag=" + tag + "_" + name + "]");
    }

    public void removeAll() {
        // манекены сначала уносим вниз, чтобы не было анимации смерти перед глазами
        run("execute as @e[type=minecraft:mannequin,tag=" + tag + "] at @s run tp @s ~ -200 ~");
        run("kill @e[tag=" + tag + "]");
    }
}
