package dev.progressionmaster.data;

import java.util.Map;

/** @param files relative path to SHA-256 of every data file */
public record Manifest(int schema, String game, String version, String generated, int objectives, Map<String, String> files) {
}
