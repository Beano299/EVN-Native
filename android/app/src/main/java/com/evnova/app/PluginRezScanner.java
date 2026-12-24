package com.evnova.app;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bounded index-only reader for Nova CE Burgerlib BRGR .rez files.
 * It reads resource type/ID pairs from resource.map; it never loads resource payloads.
 */
final class PluginRezScanner {
    private static final long MAX_REZ_BYTES = 128L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_REZ_FILES = 5000;
    private static final int MAX_ENTRIES = 100000;
    private static final int MAX_TYPES = 65536;
    private static final int REF_SIZE = 266;
    private static final byte[] MAP_NAME = new byte[] {
        'r','e','s','o','u','r','c','e','.','m','a','p',0
    };

    private PluginRezScanner() {}

    private static final class Scan {
        final Map<String, LinkedHashMap<String, String>> owners = new LinkedHashMap<>();
        final List<String> unreadable = new ArrayList<>();
        int files;
        int resourceKeys;
        long bytes;
        boolean limited;
    }

    static String report(File pluginsRoot, List<String> loadOrder, String selectedPlugin) {
        if (loadOrder == null || !loadOrder.contains(selectedPlugin)) {
            return "This plug-in is disabled, so it is not included in the active resource scan.";
        }
        Scan scan = scanEnabled(pluginsRoot, loadOrder);
        StringBuilder out = new StringBuilder();
        out.append("RESOURCE OVERLAPS INVOLVING THIS PLUG-IN\n");
        int shown = 0;
        for (Map.Entry<String, LinkedHashMap<String, String>> entry : scan.owners.entrySet()) {
            LinkedHashMap<String, String> owners = entry.getValue();
            if (owners.size() < 2 || !owners.containsKey(selectedPlugin)) continue;
            if (shown++ >= 30) break;
            out.append("• ").append(entry.getKey()).append(" — ");
            boolean first = true;
            for (String owner : owners.values()) {
                if (!first) out.append("; ");
                out.append(owner);
                first = false;
            }
            out.append('\n');
        }
        if (shown == 0) {
            out.append("No duplicate resource type/ID pairs involving this enabled plug-in were found in the scanned .rez maps.\n");
        } else if (shown > 30) {
            out.append("Further overlaps omitted from this summary.\n");
        }
        appendScanStatus(out, scan);
        return out.toString();
    }

    /** Aggregate resource overlaps between every pair of enabled Nova plug-ins. */
    static String conflictReport(File pluginsRoot, List<String> loadOrder) {
        Scan scan = scanEnabled(pluginsRoot, loadOrder);
        Map<String, List<String>> pairs = new LinkedHashMap<>();
        for (Map.Entry<String, LinkedHashMap<String, String>> entry : scan.owners.entrySet()) {
            List<String> owners = new ArrayList<>(entry.getValue().keySet());
            for (int i = 0; i < owners.size(); i++) {
                for (int j = i + 1; j < owners.size(); j++) {
                    String pair = owners.get(i) + "  ↔  " + owners.get(j);
                    List<String> keys = pairs.get(pair);
                    if (keys == null) {
                        keys = new ArrayList<>();
                        pairs.put(pair, keys);
                    }
                    keys.add(entry.getKey());
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (pairs.isEmpty()) {
            if (scan.limited || !scan.unreadable.isEmpty()) {
                out.append("RESOURCE SCAN INCOMPLETE\n\n");
                out.append("The scanner could not verify every enabled .rez file, so absence of conflicts cannot be confirmed.\n");
            } else {
                out.append("NO RESOURCE OVERLAPS DETECTED\n\n");
                out.append("No duplicate resource type/ID pairs were found between the enabled plug-ins that could be scanned.\n");
            }
        } else {
            out.append("DETECTED RESOURCE OVERLAPS\n\n");
            int shownPairs = 0;
            for (Map.Entry<String, List<String>> pair : pairs.entrySet()) {
                if (shownPairs++ >= 20) break;
                out.append(pair.getKey()).append("\n");
                out.append("  ").append(pair.getValue().size()).append(" shared resource type/ID pair(s)\n");
                for (int i = 0; i < pair.getValue().size() && i < 8; i++) {
                    out.append("  • ").append(pair.getValue().get(i)).append('\n');
                }
                if (pair.getValue().size() > 8) out.append("  • Additional shared resources omitted.\n");
                out.append('\n');
            }
            if (shownPairs > 20) out.append("Further plug-in pairs omitted.\n");
        }
        appendScanStatus(out, scan);
        out.append("\nA shared resource type/ID confirms an overlap between the listed plug-ins. It is a potential compatibility issue, not proof of a runtime failure; actual engine override precedence is not verified.");
        return out.toString();
    }

    /** Returns every enabled plug-in involved in at least one shared resource. */
    static List<String> conflictingPlugins(File pluginsRoot, List<String> loadOrder) {
        Scan scan = scanEnabled(pluginsRoot, loadOrder);
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (LinkedHashMap<String, String> owners : scan.owners.values()) {
            if (owners.size() > 1) names.addAll(owners.keySet());
        }
        return new ArrayList<>(names);
    }

    private static Scan scanEnabled(File pluginsRoot, List<String> loadOrder) {
        Scan scan = new Scan();
        if (pluginsRoot == null || loadOrder == null || loadOrder.isEmpty()) return scan;
        File root;
        try {
            root = pluginsRoot.getCanonicalFile();
        } catch (IOException e) {
            addWarning(scan, "The plug-ins folder could not be verified.");
            return scan;
        }
        for (int position = 0; position < loadOrder.size(); position++) {
            String plugin = loadOrder.get(position);
            File entry = new File(root, plugin);
            try {
                if (java.nio.file.Files.isSymbolicLink(entry.toPath())) {
                    addWarning(scan, plugin + ": symbolic-link entries are not scanned.");
                    continue;
                }
                File canonical = entry.getCanonicalFile();
                if (!canonical.getParentFile().equals(root)) {
                    addWarning(scan, plugin + ": enabled entry resolves outside the plug-ins folder.");
                    continue;
                }
                if (!canonical.exists()) {
                    addWarning(scan, plugin + ": enabled entry is missing from the plug-ins folder.");
                    continue;
                }
                if (canonical.isDirectory()) {
                    walkRezFiles(canonical, canonical, plugin, position + 1, scan);
                } else if (canonical.isFile()
                        && canonical.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".rez")) {
                    scanRezFile(canonical, plugin, position + 1, scan);
                } else {
                    addWarning(scan, plugin + ": enabled entry is not a .rez file or plug-in folder.");
                }
            } catch (IOException e) {
                addWarning(scan, plugin + ": plug-in entry could not be verified.");
            }
            if (scan.limited) break;
        }
        return scan;
    }

    private static void appendScanStatus(StringBuilder out, Scan scan) {
        out.append("\nScanned ").append(scan.files).append(" .rez file(s) (")
            .append(scan.bytes / (1024L * 1024L)).append(" MiB of index files). ");
        out.append("Saved load-order positions are shown in plug-in details; actual engine override precedence has not been verified.\n");
        if (!scan.unreadable.isEmpty()) {
            out.append("\nUNREADABLE .REZ FILES\n");
            for (int i = 0; i < scan.unreadable.size() && i < 10; i++) {
                out.append("• ").append(scan.unreadable.get(i)).append('\n');
            }
            if (scan.unreadable.size() > 10) out.append("• Additional unreadable files omitted.\n");
        }
        if (scan.limited) out.append("\nScan stopped at a safety limit. Results may be incomplete.\n");
    }

    private static void walkRezFiles(File pluginRoot, File folder, String plugin, int position, Scan scan) {
        if (scan.limited) return;
        File[] children = folder.listFiles();
        if (children == null) {
            addWarning(scan, plugin + ": a folder could not be read.");
            return;
        }
        for (File child : children) {
            if (scan.limited) return;
            try {
                if (java.nio.file.Files.isSymbolicLink(child.toPath())) {
                    addWarning(scan, plugin + ": a symbolic-link item was skipped.");
                    continue;
                }
                File canonical = child.getCanonicalFile();
                File canonicalParent = folder.getCanonicalFile();
                if (!canonical.toPath().startsWith(pluginRoot.toPath())
                        || !canonical.getParentFile().equals(canonicalParent)) {
                    addWarning(scan, plugin + ": a symbolic link or out-of-folder item was skipped.");
                    continue;
                }
                if (child.isDirectory()) {
                    walkRezFiles(pluginRoot, canonical, plugin, position, scan);
                } else if (child.isFile() && child.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".rez")) {
                    scanRezFile(child, plugin, position, scan);
                }
            } catch (IOException e) {
                addWarning(scan, plugin + ": an item could not be verified.");
            }
        }
    }

    private static void scanRezFile(File file, String plugin, int position, Scan scan) {
        if (scan.limited) return;
        if (++scan.files > MAX_REZ_FILES || file.length() > MAX_REZ_BYTES
                || scan.bytes + file.length() > MAX_TOTAL_BYTES) {
            scan.limited = true;
            return;
        }
        scan.bytes += file.length();
        try {
            Set<String> keys = readKeys(file);
            if (scan.resourceKeys + keys.size() > 250000) {
                scan.limited = true;
                return;
            }
            scan.resourceKeys += keys.size();
            String source = plugin + " (load position " + position + ", " + file.getName() + ")";
            for (String key : keys) {
                LinkedHashMap<String, String> owners = scan.owners.get(key);
                if (owners == null) {
                    owners = new LinkedHashMap<>();
                    scan.owners.put(key, owners);
                }
                owners.put(plugin, source);
            }
        } catch (Exception e) {
            addWarning(scan, plugin + "/" + file.getName() + ": invalid or unsupported .rez map.");
        }
    }

    private static void addWarning(Scan scan, String warning) {
        if (scan.unreadable.size() < 50) scan.unreadable.add(warning);
    }

    private static Set<String> readKeys(File file) throws IOException {
        Set<String> keys = new LinkedHashSet<>();
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length < 24 || length > MAX_REZ_BYTES) throw new IOException("size");
            if (raf.readByte() != 'B' || raf.readByte() != 'R'
                    || raf.readByte() != 'G' || raf.readByte() != 'R') throw new IOException("magic");
            long groups = le32(raf, 4);
            long base = le32(raf, 16);
            long countLong = le32(raf, 20);
            if (groups != 1 || countLong < 1 || countLong > MAX_ENTRIES) throw new IOException("header");
            int count = (int) countLong;
            long tableBytes = countLong * 12L;
            requireRange(24, tableBytes, length);

            int mapEntry = count - 1;
            for (int i = count - 1; i >= 0; i--) {
                long nameOffset = le32(raf, 24L + 12L * i + 8);
                if (nameOffset == 0 || nameOffset > length - 12 - MAP_NAME.length) continue;
                long nameAt = 12L + nameOffset;
                if (matches(raf, nameAt, MAP_NAME)) {
                    mapEntry = i;
                    break;
                }
            }
            long mapOffset = le32(raf, 24L + 12L * mapEntry);
            long mapLength = le32(raf, 24L + 12L * mapEntry + 4);
            requireRange(mapOffset, mapLength, length);
            if (mapLength < 8) throw new IOException("map header");

            long typeList = be32(raf, mapOffset);
            long typeCountLong = be32(raf, mapOffset + 4);
            if (typeCountLong > MAX_TYPES) throw new IOException("type count");
            requireRange(typeList, typeCountLong * 12L, mapLength);
            for (int t = 0; t < (int) typeCountLong; t++) {
                long typeAt = mapOffset + typeList + 12L * t;
                byte[] type = new byte[4];
                raf.seek(typeAt);
                raf.readFully(type);
                long listOffset = be32(raf, typeAt + 4);
                long resourceCount = be32(raf, typeAt + 8);
                if (resourceCount > MAX_ENTRIES) throw new IOException("resource count");
                long refsBytes = resourceCount * REF_SIZE;
                requireRange(listOffset, refsBytes, mapLength);
                for (int r = 0; r < (int) resourceCount; r++) {
                    long refAt = mapOffset + listOffset + (long) REF_SIZE * r;
                    long index = be32(raf, refAt);
                    byte[] refType = new byte[4];
                    raf.seek(refAt + 4);
                    raf.readFully(refType);
                    if (!same(type, refType)) throw new IOException("resource type");
                    int id = (short) be16(raf, refAt + 8);
                    long entryIndex = index - base;
                    if (entryIndex < 0 || entryIndex >= count) throw new IOException("entry index");
                    long entryAt = 24L + 12L * entryIndex;
                    long dataOffset = le32(raf, entryAt);
                    long dataSize = le32(raf, entryAt + 4);
                    requireRange(dataOffset, dataSize, length);
                    keys.add(typeText(type) + " " + id);
                }
            }
        }
        return keys;
    }

    private static boolean matches(RandomAccessFile raf, long at, byte[] expected) throws IOException {
        if (at < 0 || at > raf.length() - expected.length) return false;
        raf.seek(at);
        for (byte value : expected) if (raf.readByte() != value) return false;
        return true;
    }

    private static boolean same(byte[] a, byte[] b) {
        for (int i = 0; i < 4; i++) if (a[i] != b[i]) return false;
        return true;
    }

    private static String typeText(byte[] type) {
        StringBuilder text = new StringBuilder(4);
        for (byte value : type) {
            int c = value & 255;
            text.append(c >= 32 && c <= 126 ? (char)c : String.format("\\x%02X", c));
        }
        return text.toString();
    }

    private static long le32(RandomAccessFile raf, long at) throws IOException {
        requireRange(at, 4, raf.length());
        raf.seek(at);
        return (raf.readUnsignedByte()) | ((long)raf.readUnsignedByte() << 8)
            | ((long)raf.readUnsignedByte() << 16) | ((long)raf.readUnsignedByte() << 24);
    }

    private static long be32(RandomAccessFile raf, long at) throws IOException {
        requireRange(at, 4, raf.length());
        raf.seek(at);
        return ((long)raf.readUnsignedByte() << 24) | ((long)raf.readUnsignedByte() << 16)
            | ((long)raf.readUnsignedByte() << 8) | raf.readUnsignedByte();
    }

    private static int be16(RandomAccessFile raf, long at) throws IOException {
        requireRange(at, 2, raf.length());
        raf.seek(at);
        return (raf.readUnsignedByte() << 8) | raf.readUnsignedByte();
    }

    private static void requireRange(long offset, long size, long limit) throws IOException {
        if (offset < 0 || size < 0 || offset > limit || size > limit - offset) {
            throw new IOException("out of range");
        }
    }
}
