package local.hoverzh;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Compare Python's real installed docstrings with Java's runtime matching rules. */
public final class TorchChecks {
    public static void main(String[] args) throws Exception {
        var fixture = Files.readAllLines(Path.of(args[0]));
        var missed = new ArrayList<String>();
        for (String row : fixture) {
            String[] fields = row.split("\t");
            String api = fields[0];
            String name = api.substring(api.lastIndexOf('.') + 1);
            String doc = new String(Base64.getDecoder().decode(fields[1]), StandardCharsets.UTF_8);
            TorchBook byName = TorchBook.find(api, name, null);
            TorchBook byText = TorchBook.find(null, name, doc);
            if (byName == null || !byName.equals(byText)) missed.add(api);
        }
        System.out.printf("Matched %d/%d real docstrings. Misses: %s%n",
                fixture.size() - missed.size(), fixture.size(), missed);
        if (!missed.isEmpty() || fixture.isEmpty()) throw new AssertionError();
    }
}
