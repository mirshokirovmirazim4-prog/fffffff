package dev.rift;

public record Vec(double x, double y, double z) {
    public static final Vec UP = new Vec(0, 1, 0);
    public Vec add(Vec o) { return new Vec(x + o.x, y + o.y, z + o.z); }
    public Vec add(double a, double b, double c) { return new Vec(x + a, y + b, z + c); }
    public Vec sub(Vec o) { return new Vec(x - o.x, y - o.y, z - o.z); }
    public Vec mul(double k) { return new Vec(x * k, y * k, z * k); }
    public Vec lerp(Vec o, double t) { return add(o.sub(this).mul(t)); }
    public Vec cross(Vec o) { return new Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x); }
    public double length() { return Math.sqrt(x * x + y * y + z * z); }
    public Vec norm() { double l = length(); return l < 1e-6 ? UP : mul(1 / l); }
    public float yawTo(Vec o) { return (float) Math.toDegrees(Math.atan2(-(o.x - x), o.z - z)); }
    public float pitchTo(Vec o) {
        Vec d = o.sub(this);
        return (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
    }
}
