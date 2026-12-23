package dev.storageencoder;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static dev.storageencoder.LogicTest.check;
import static dev.storageencoder.Model.*;

final class MigrationTest {
    static void verify() throws IOException {
        Path root=Files.createTempDirectory("storage-encoder-test");
        Path current=root.resolve("storage_encoder/world.json");
        Path legacy=Files.createDirectories(root.resolve("watersort")).resolve("world.json");
        Path keys=root.resolve("options.txt");
        try {
            var data=new Model();
            data.count16=2;
            data.reverseNumbers=true;
            var box=new Box(new Point(4,5,6),new Point(5,5,6));
            data.boxes.put("左 64 · 水道 3 B",box);
            data.progress.put("L3/6",5);
            String json=new Gson().toJson(data);
            Files.writeString(legacy,json);
            var migrated=WorldIO.loadProfile(current);
            check(migrated.count16==2 && migrated.reverseNumbers && migrated.progress.get("L3/6")==5);
            check(migrated.boxes.get(new Address(Kind.LANE,3,64,true).key(false)).equals(box));
            check(Files.readString(legacy).equals(json) && Files.exists(current));
            Files.writeString(legacy,"{}");
            check(WorldIO.loadProfile(current).count16==2);
            Files.writeString(keys,"key_key.watersort.open:key.keyboard.o\nkey_key.storage_encoder.open:key.keyboard.u\n"
                    +"key_key.watersort.mark:key.mouse.4\nkey_key.watersort.stop:key.keyboard.unknown\n");
            check(LegacySettings.keys(keys).equals(Map.of("mark","key.mouse.4","stop","key.keyboard.unknown")));
        } finally {
            for (var path:List.of(keys,current,legacy,current.getParent(),legacy.getParent(),root)) Files.deleteIfExists(path);
        }
    }
}
