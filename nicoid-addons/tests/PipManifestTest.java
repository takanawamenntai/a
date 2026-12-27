import app.takanawamenntai.nicoid.PipManifest;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
public final class PipManifestTest {
    public static void main(String[] args) throws Exception {
        byte[] original = Files.readAllBytes(Paths.get(args[0]));
        byte[] changed = PipManifest.enable(original);
        if (Arrays.equals(original, changed)) throw new AssertionError("Missing PiP declarations");
        if (!Arrays.equals(changed, PipManifest.enable(changed))) throw new AssertionError("PiP edit is not idempotent");
        if (changed.length <= original.length) throw new AssertionError("Unexpected manifest truncation");
        Files.write(Paths.get(args[1]), changed);
        System.out.println("Compiled manifest PiP insertion and idempotency passed");
    }
}
