package dev.storageencoder;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Read-only compatibility with WaterSort and Storage Encoder through 1.3.0. */
final class LegacySettings {
    static Path source(Path current) {
        if (!Files.notExists(current)) return current;
        Path old=current.getParent().resolveSibling("watersort").resolve(current.getFileName());
        return Files.isRegularFile(old)?old:current;
    }

    static void renameLanes(Model profile) throws IOException {
        var boxes=new LinkedHashMap<String,Model.Box>();
        for (var entry:profile.boxes.entrySet()) {
            String name=entry.getKey().replace(" · 水道 "," · 通道 ");
            if (boxes.putIfAbsent(name,entry.getValue())!=null)
                throw new IOException("旧配置中存在重复箱位 "+name);
        }
        profile.boxes=boxes;
    }

    static Map<String,String> keys(Path options) throws IOException {
        Map<String,String> legacy=new HashMap<>();
        if (!Files.isRegularFile(options)) return legacy;
        Set<String> current=new HashSet<>();
        try (var reader=Files.newBufferedReader(options)) {
            for (String line;(line=reader.readLine())!=null;) {
                if (!line.startsWith("key_key.")) continue;
                for (String id:List.of("open","mark","stop","toggle")) {
                    String old="key_key.watersort."+id+":";
                    if (line.startsWith(old)) legacy.put(id,line.substring(old.length()));
                    if (line.startsWith("key_key."+StorageEncoder.ID+"."+id+":")) current.add(id);
                }
            }
        }
        legacy.keySet().removeAll(current);
        return legacy;
    }
}
