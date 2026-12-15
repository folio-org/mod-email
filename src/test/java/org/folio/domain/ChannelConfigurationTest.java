package org.folio.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.junit.Test;

import io.vertx.core.json.JsonObject;

public class ChannelConfigurationTest {

  @Test
  public void roundTrip_smtp() {
    var smtp = new SmtpConfiguration().withHost("localhost").withPort(2500).withFrom("a@b.c");
    var original = new ChannelConfiguration(DeliveryChannel.Channel.SMTP, smtp);

    var json = original.toJson();

    assertEquals("SMTP", json.getString("channel"));
    assertEquals("localhost", json.getJsonObject("configuration").getString("host"));
    var restored = ChannelConfiguration.fromJson(json);
    assertEquals(DeliveryChannel.Channel.SMTP, restored.channel());
    assertTrue(restored.configuration() instanceof SmtpConfiguration);
    assertEquals(original, restored);
  }

  @Test
  public void roundTrip_ses() {
    var ses = new SesConfiguration().withRegion("eu-west-1").withConfigurationSetName("set")
      .withFrom("a@b.c").withExpirationHours(5);
    var original = new ChannelConfiguration(DeliveryChannel.Channel.SES, ses);

    var json = original.toJson();

    assertEquals("SES", json.getString("channel"));
    assertEquals("eu-west-1", json.getJsonObject("configuration").getString("region"));
    var restored = ChannelConfiguration.fromJson(json);
    assertEquals(DeliveryChannel.Channel.SES, restored.channel());
    assertTrue(restored.configuration() instanceof SesConfiguration);
    assertEquals(original, restored);
  }

  @Test
  public void fromJson_unknownChannel_throws() {
    var json = new JsonObject().put("channel", "PIGEON").put("configuration", new JsonObject());

    var e = assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));

    assertEquals("Unknown delivery channel: PIGEON", e.getMessage());
  }

  @Test
  public void fromJson_missingChannel_throws() {
    var json = new JsonObject().put("host", "localhost");

    var e = assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));

    assertEquals("Unknown delivery channel: null", e.getMessage());
  }

  @Test
  public void fromJson_nonStringChannel_throwsIllegalArgument() {
    var json = new JsonObject().put("channel", 5).put("configuration", new JsonObject());

    var e = assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));

    assertEquals("Unknown delivery channel: 5", e.getMessage());
  }

  @Test
  public void fromJson_missingConfiguration_throwsIllegalArgument() {
    var json = new JsonObject().put("channel", "SES");

    assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));
  }

  @Test
  public void fromJson_configurationIsNotAnObject_throwsIllegalArgument() {
    var json = new JsonObject().put("channel", "SES").put("configuration", "us-east-1");

    assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));
  }

  @Test
  public void fromJson_configurationInvalidForChannel_throwsIllegalArgument() {
    var json = new JsonObject()
      .put("channel", "SES")
      .put("configuration", new JsonObject().put("host", "smtp.folio.org"));

    assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));
  }

  @Test
  public void fromJson_lowercaseChannel_throwsIllegalArgument() {
    var json = new JsonObject().put("channel", "ses").put("configuration", new JsonObject());

    assertThrows(IllegalArgumentException.class, () -> ChannelConfiguration.fromJson(json));
  }
}
