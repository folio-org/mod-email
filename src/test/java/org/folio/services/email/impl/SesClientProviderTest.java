package org.folio.services.email.impl;

import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import org.folio.rest.jaxrs.model.SesConfiguration;
import org.junit.After;
import org.junit.Test;

public class SesClientProviderTest {

  private final SesClientProvider provider = new SesClientProvider();

  @After
  public void tearDown() {
    provider.cleanAll();
  }

  @Test
  public void get_sameRegion_returnsCachedClient() {
    var first = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    var second = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));

    assertSame(first, second);
  }

  @Test
  public void get_regionChanged_rebuildsClient() {
    var first = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    var second = provider.get("diku", new SesConfiguration().withRegion("us-east-1"));

    assertNotSame(first, second);
  }

  @Test
  public void get_otherTenant_returnsOtherClient() {
    var config = new SesConfiguration().withRegion("eu-central-1");

    assertNotSame(provider.get("diku", config), provider.get("other", config));
  }

  @Test
  public void remove_keepsSharedHttpClientUsableForOtherTenants() {
    var config = new SesConfiguration().withRegion("eu-central-1");
    provider.get("diku", config);
    var other = provider.get("other", config);

    provider.remove("diku");

    assertSame(other, provider.get("other", config));
    assertNotSame(other, provider.get("diku", config));
  }

  @Test
  public void get_regionWithWhitespace_isTreatedAsSameRegion() {
    var first = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    var second = provider.get("diku", new SesConfiguration().withRegion(" eu-central-1 "));

    assertSame(first, second);
  }

  @Test
  public void get_regionRemoved_rebuildsClient() {
    var first = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    var second = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    assertSame(first, second);

    System.setProperty("aws.region", "us-west-2");
    try {
      var third = provider.get("diku", new SesConfiguration());
      assertNotSame(first, third);
    } finally {
      System.clearProperty("aws.region");
    }
  }

  @Test
  public void remove_unknownTenant_doesNothing() {
    provider.remove("never-seen");

    var client = provider.get("diku", new SesConfiguration().withRegion("eu-central-1"));
    assertSame(client, provider.get("diku", new SesConfiguration().withRegion("eu-central-1")));
  }

  @Test
  public void cleanAll_thenGet_buildsNewClient() {
    var config = new SesConfiguration().withRegion("eu-central-1");
    var first = provider.get("diku", config);

    provider.cleanAll();
    var second = provider.get("diku", config);

    assertNotSame(first, second);
  }
}
