package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.Charset;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DiagramCacheHelperTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void usesSha256HexKey() {
        assertThat(DiagramCacheHelper.cacheKey("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    public void readsWritesAndRejectsCorruptCacheEntries() throws Exception {
        final File cacheRoot = temporaryFolder.getRoot();
        final String key = DiagramCacheHelper.cacheKey("normalized TeX");
        final String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>";

        assertThat(DiagramCacheHelper.read(cacheRoot, key)).isNull();
        DiagramCacheHelper.write(cacheRoot, key, svg);
        assertThat(DiagramCacheHelper.read(cacheRoot, key)).isEqualTo(svg);

        final File corrupt = new File(DiagramCacheHelper.cacheDirectory(cacheRoot), key + ".svg");
        try (FileOutputStream output = new FileOutputStream(corrupt)) {
            output.write("not svg".getBytes(Charset.forName("UTF-8")));
        }
        assertThat(DiagramCacheHelper.read(cacheRoot, key)).isNull();
        assertThat(corrupt).doesNotExist();
    }
}
