import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.jar.JarFile;

class RuntimeSmoke {
    public static void main(String[] args) throws Exception {
        var home = Path.of(args[0]);
        if (!Files.isSameFile(home, Path.of(System.getProperty("java.home")))) {
            throw new AssertionError("Unexpected JVM home");
        }
        for (String file : new String[]{"lib/jvm.lib", "lib/jawt.lib", "lib/fonts/FiraCode-Regular.ttf"}) {
            if (Files.exists(home.resolve(file))) throw new AssertionError("Unexpected runtime file: " + file);
        }
        for (String tag : new String[]{"zh-CN", "zh-TW", "en-US"}) {
            var day = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, Locale.forLanguageTag(tag));
            if (!day.equals(tag.startsWith("zh") ? "星期一" : "Monday")) throw new AssertionError(tag + " " + day);
        }
        var font = new Font(Font.MONOSPACED, Font.PLAIN, 16);
        if (font.canDisplayUpTo("0123456789") != -1) throw new AssertionError("Missing digit glyphs");
        Class.forName("com.chow.pomegranate.MainKt", false, RuntimeSmoke.class.getClassLoader());
        checkEnums(Path.of(args[1]));
    }

    // Only the shrunk distribution exposes missing enum methods used by the course picker.
    private static void checkEnums(Path app) throws Exception {
        int checked = 0;
        try (var jars = Files.newDirectoryStream(app, "*shared-jvm*.jar")) {
            for (var path : jars) {
                try (var jar = new JarFile(path.toFile())) {
                    for (var entry : java.util.Collections.list(jar.entries())) {
                        var name = entry.getName();
                        if (!name.startsWith("com/chow/pomegranate/") || !name.endsWith(".class")) continue;
                        var type = Class.forName(name.substring(0, name.length() - 6).replace('/', '.'),
                                false, RuntimeSmoke.class.getClassLoader());
                        if (!type.isEnum()) continue;
                        type.getDeclaredMethod("values");
                        type.getDeclaredMethod("valueOf", String.class);
                        checked++;
                    }
                }
            }
        }
        if (checked == 0) throw new AssertionError("No application enums checked");
    }
}
