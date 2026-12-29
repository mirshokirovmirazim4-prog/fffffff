package dev.rift;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Настройки: config/riftfinisher.json. Время в тиках (20 тиков = 1 секунда). */
public final class Config {
    public boolean playOnPlayerKill = true;
    public boolean demoEnabled = true;
    public boolean screenFilters = true;
    public int grabEnd = 8, throwEnd = 24, rushEnd = 40, warpEnd = 46, catchEnd = 60;
    public int chargeEnd = 76, impactTick = 80, finalStart = 100, cameraEnd = 120, cleanupTick = 180;
    public double distance = 4.0, bladeBehind = 3.0, catchHeight = 2.5;
    public double coreMaxRadius = 0.45, waveRadius = 8.0, craterRadius = 3.0, shakeStrength = 0.35;
    public int coreParticles = 40, warpStreaks = 24, rays = 60, spikes = 14, debris = 40;
    public float[] mainColor = {0.62f, 0.25f, 1.0f};
    public float[] accentColor = {1.0f, 0.72f, 0.2f};

    public static Config load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("riftfinisher.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Config c = gson.fromJson(Files.readString(file), Config.class);
                if (c != null) return c;
            } else {
                Files.writeString(file, gson.toJson(new Config()));
            }
        } catch (Exception e) {
            System.err.println("[RiftFinisher] Ошибка настроек, беру стандартные: " + e);
        }
        return new Config();
    }
}
