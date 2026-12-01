/*
 * RevA6000mp — sortie « nom<TAB>count<TAB>count2 » de notre lecteur, au même format que
 * `exiftool -T -FileName -ShutterCount -ShutterCount2`, pour la vérification croisée. GPLv3.
 */
package com.reva6000mp.test;

import java.io.File;
import java.util.Arrays;

import com.reva6000mp.web.ShutterCount;

public final class ShutterCrossCheck {
    public static void main(String[] args) throws Exception {
        File[] files = new File(args[0]).listFiles();
        Arrays.sort(files);
        for (File f : files) {
            ShutterCount.Result r = ShutterCount.read(f);
            System.out.println(f.getName() + "\t" + (r.count < 0 ? "-" : String.valueOf(r.count))
                    + "\t" + (r.count2 < 0 ? "-" : String.valueOf(r.count2)));
        }
    }
}
