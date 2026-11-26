package tr.com.envapp.vpn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VpnSiteStoreTest {

  @Test
  void missingFileCreatesEmptyList(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("vpn-sites.json");
    VpnSiteStore store = new VpnSiteStore(f);
    VpnSiteStore.Data d = store.load();
    assertTrue(Files.exists(f));
    assertEquals(0, d.getSites().size());
    assertNull(d.getLastConnectedSite());
  }

  @Test
  void roundTripKeepsFieldsAndOrder(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("vpn-sites.json");
    VpnSiteStore store = new VpnSiteStore(f);
    VpnSiteStore.Data d = new VpnSiteStore.Data();
    VpnSiteDTO b = new VpnSiteDTO("B", VpnClient.FORTI, "TunnelB", "ub", "pb", 2);
    VpnSiteDTO a = new VpnSiteDTO("A", VpnClient.GLOBALPROTECT, "a.example.com", "ua", "pa", 1);
    a.setCheckHost("10.0.0.1");
    a.setNote("not");
    d.getSites().add(b);
    d.getSites().add(a);
    d.setLastConnectedSite("A");
    store.save(d);

    VpnSiteStore.Data r = store.load();
    assertEquals("A", r.getLastConnectedSite());
    assertEquals(2, r.getSites().size());
    assertEquals("A", r.getSites().get(0).getName());
    assertEquals("a.example.com", r.getSites().get(0).getPortal());
    assertNull(r.getSites().get(0).getTunnelName());
    assertEquals("10.0.0.1", r.getSites().get(0).getCheckHost());
    assertEquals("not", r.getSites().get(0).getNote());
    assertEquals("TunnelB", r.getSites().get(1).getTunnelName());
    assertNull(r.getSites().get(1).getPortal());
    assertEquals("pb", r.getSites().get(1).getPassword());
  }

  @Test
  void unknownFieldsAreIgnored(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("vpn-sites.json");
    String json = "{ \"lastConnectedSite\": null, \"future\": 1, \"sites\": [ { \"name\": \"X\", \"client\": \"FORTI\", \"tunnelName\": \"T\", \"extra\": true } ] }";
    Files.writeString(f, json, StandardCharsets.UTF_8);
    VpnSiteStore.Data d = new VpnSiteStore(f).load();
    assertEquals(1, d.getSites().size());
    assertEquals("T", d.getSites().get(0).getTarget());
  }

  @Test
  void setTargetSwitchesFieldByClient() {
    VpnSiteDTO s = new VpnSiteDTO();
    s.setClient(VpnClient.FORTI);
    s.setTarget("T1");
    assertEquals("T1", s.getTunnelName());
    assertNull(s.getPortal());
    s.setClient(VpnClient.GLOBALPROTECT);
    s.setTarget("p.example.com");
    assertEquals("p.example.com", s.getPortal());
    assertNull(s.getTunnelName());
  }
}
