package kz.tvpult;

import org.json.JSONObject;

import java.io.IOException;
import java.util.List;

/** «Телефон» на компьютере: держит связь с облаком и выполняет команды на mock_tv.py. */
public class CloudTest {
    public static void main(String[] args) throws Exception {
        String url = CloudLink.wsUrl(args[0]);
        int seconds = Integer.parseInt(args[1]);
        CloudLink link = new CloudLink(url, 3, new CloudLink.Handler() {
            @Override
            public JSONObject execute(List<String> commands) {
                try {
                    String last = null;
                    for (String c : commands) {
                        if (Commands.ON.equals(c)) { last = "WoL"; continue; }
                        LgTv tv = new LgTv("127.0.0.1", "KEY123");
                        try {
                            tv.connect(null);
                            last = Commands.execute(tv, c, 3);
                        } finally {
                            tv.close();
                        }
                    }
                    System.out.println("phone: " + commands + " -> " + last);
                    return CloudLink.result(true, null, last);
                } catch (TvException e) {
                    System.out.println("phone: " + commands + " -> TV error " + e.getMessage());
                    return CloudLink.result(false, "tv", e.getMessage());
                } catch (IOException e) {
                    return CloudLink.result(false, "unreachable", e.toString());
                }
            }

            @Override
            public void onConnected(CloudLink l) {
                LgTv tv = new LgTv("127.0.0.1", "KEY123");
                try {
                    tv.connect(null);
                    l.send(new JSONObject().put("type", "channels").put("list", Commands.channelCatalog(tv)));
                    l.send(new JSONObject().put("type", "apps").put("list", Commands.launchPoints(tv)));
                    l.send(new JSONObject().put("type", "inputs").put("list", Commands.inputCatalog(tv)));
                    System.out.println("phone: catalog sent");
                } catch (Exception e) {
                    System.out.println("phone: catalog failed " + e);
                } finally {
                    tv.close();
                }
            }

            @Override
            public void onStatus(String status, boolean connected) {
                System.out.println("phone status: " + status);
            }
        });
        Thread t = new Thread(link::run);
        t.start();
        Thread.sleep(seconds * 1000L);
        link.stop();
        t.join(5000);
    }
}
