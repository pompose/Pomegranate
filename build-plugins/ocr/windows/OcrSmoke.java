import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;

// Exercise Tess4J, the JNI dispatch library and the model from the packaged classpath.
class OcrSmoke {
    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("ocr-smoke");
        var model = directory.resolve("eng.traineddata");
        try (var stream = Tesseract.class.getResourceAsStream("/tessdata/eng.traineddata")) {
            Files.copy(stream, model);
            var engine = new Tesseract();
            engine.setDatapath(directory.toString());
            engine.setLanguage("eng");
            engine.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_LINE);
            engine.setVariable("tessedit_char_whitelist", "123abcdmnvxz");

            var image = ImageIO.read(Path.of("build-plugins/ocr/windows/ac2c.png").toFile());
            int width = image.getWidth(), height = image.getHeight();
            var data = ByteBuffer.allocateDirect(width * height);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) data.put((byte) image.getRGB(x, y));
            }
            var result = engine.doOCR(width, height, data.flip(), 8, null, null).trim();
            if (!result.equals("ac2c")) throw new AssertionError("Unexpected OCR result: " + result);
        } finally {
            Files.deleteIfExists(model);
            Files.delete(directory);
        }
    }
}
