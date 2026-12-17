import java.util.List;
import java.util.UUID;
import java.time.Duration;
import omcache.OmCacheClient;

public class ClientDemo {
    public static void main(String[] args) throws Exception {
        int port = args.length == 0 ? 6380 : Integer.parseInt(args[0]);
        try (var client = OmCacheClient.connect("127.0.0.1",port)) {
            String key = "demo:" + UUID.randomUUID();
            client.set(key, "Omkar Phapal", Duration.ofSeconds(30));
            System.out.println(client.get(key));
            System.out.println(client.pipeline(List.of(
                    new String[]{"TYPE", key},
                    new String[]{"PTTL", key}
            )));
            System.out.println(client.commandAsync("PING").get());
        }
    }
}
