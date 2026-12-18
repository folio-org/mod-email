package org.folio.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.junit.Test;

import io.vertx.core.json.JsonObject;

public class EmailConfigurationTest {

  @Test
  public void smtpConfiguration_isEmailConfiguration() {
    assertTrue(EmailConfiguration.class.isAssignableFrom(SmtpConfiguration.class));
  }

  @Test
  public void sesConfiguration_isEmailConfiguration() {
    assertTrue(EmailConfiguration.class.isAssignableFrom(SesConfiguration.class));
  }

  @Test
  public void sesConfiguration_rejectsUnknownProperty() {
    JsonObject json = JsonObject.mapFrom(Map.of("host", "x"));
    assertThrows(IllegalArgumentException.class, () -> json.mapTo(SesConfiguration.class));
  }

  @Test
  public void deliveryChannel_parsesEnum() {
    DeliveryChannel channel = new JsonObject().put("channel", "SES").mapTo(DeliveryChannel.class);
    assertEquals(DeliveryChannel.Channel.SES, channel.getChannel());
  }
}
