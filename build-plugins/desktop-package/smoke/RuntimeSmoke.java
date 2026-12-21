import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.Locale;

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
    }
}
