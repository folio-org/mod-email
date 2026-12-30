package org.folio.services.email.impl;

import static io.vertx.core.json.JsonObject.mapFrom;
import static org.folio.util.StubUtils.buildSmtpConfiguration;
import static org.folio.util.StubUtils.createConfigurations;
import static org.folio.util.StubUtils.initModConfigStub;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import javax.ws.rs.core.MediaType;

import io.vertx.core.json.JsonObject;
import org.apache.commons.lang3.RandomStringUtils;
import org.folio.domain.ChannelConfiguration;
import org.folio.rest.jaxrs.model.Configurations;
import org.folio.rest.jaxrs.model.DeliveryChannel;
import org.folio.rest.jaxrs.model.EmailEntity;
import org.folio.rest.jaxrs.model.EmailHeader;
import org.folio.rest.jaxrs.model.Identity;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.folio.rest.jaxrs.model.SmtpConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.github.tomakehurst.wiremock.common.ConsoleNotifier;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit.WireMockRule;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.ext.mail.MailClient;
import io.vertx.ext.mail.MailMessage;
import io.vertx.ext.mail.MailResult;
import org.mockito.ArgumentCaptor;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;

@RunWith(VertxUnitRunner.class)
public class MailServiceImplTest {

  private static final String ADDRESS_TEMPLATE = "%s@localhost";
  private static final String AUTH_METHODS = "CRAM-MD5 LOGIN PLAIN";
  private static final String TENANT_ID = "test_tenant";

  @Rule
  public WireMockRule mockServer = new WireMockRule(
    WireMockConfiguration.wireMockConfig()
      .dynamicPort()
      .notifier(new ConsoleNotifier(true)));

  @Test
  public void messageShouldIncludeAuthMethodsFromConfiguration(TestContext context) {
    Configurations configurations = createConfigurations("user", "pws", "localhost",
      "2500", AUTH_METHODS);
    initModConfigStub(mockServer.port(), configurations);

    SmtpConfiguration smtpConfiguration = buildSmtpConfiguration("user", "pws", "localhost",
      2500, AUTH_METHODS);

    String sender = String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(7));
    String recipient = String.format(ADDRESS_TEMPLATE, RandomStringUtils.insecure().nextAlphabetic(5));
    String msg = "Test text for the message. Random text: " + RandomStringUtils.insecure().nextAlphabetic(20);

    EmailEntity emailEntity = new EmailEntity()
      .withNotificationId("1")
      .withTo(recipient)
      .withFrom(sender)
      .withHeader("Reset password")
      .withBody(msg)
      .withOutputFormat(MediaType.TEXT_PLAIN);

    String tenantId = "test_tenant";

    var mailServiceImpl = new MailServiceImpl(Vertx.vertx());
    mailServiceImpl.sendEmail(tenantId, smtpEnvelope(smtpConfiguration), mapFrom(emailEntity))
      .onComplete(context.asyncAssertFailure(
        x -> assertThat(mailServiceImpl.getMailConfig(tenantId).getAuthMethods(), is(AUTH_METHODS))));
  }

  @Test
  public void resolveFrom_usesIdentityWithNameFormattedAsRfc5322() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices"),
      new Identity().withAddress("circulation@folio.org")));

    assertEquals("\"Library Notices\" <library-notices@folio.org>",
      MailServiceImpl.resolveFrom("library-notices@folio.org", smtpConfiguration));
  }

  @Test
  public void resolveFrom_usesAddressOnlyWhenIdentityHasNoName() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("circulation@folio.org")));

    assertEquals("circulation@folio.org",
      MailServiceImpl.resolveFrom("circulation@folio.org", smtpConfiguration));
  }

  @Test
  public void resolveFrom_returnsOriginalFromWhenNoIdentityMatches() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices")));

    assertEquals("other@folio.org",
      MailServiceImpl.resolveFrom("other@folio.org", smtpConfiguration));
  }

  @Test
  public void resolveFrom_returnsOriginalFromWhenIdentitiesAreEmpty() {
    assertEquals("sender@folio.org",
      MailServiceImpl.resolveFrom("sender@folio.org", new SmtpConfiguration()));
  }

  @Test
  public void resolveFrom_returnsEmptyStringWhenFromIsBlank() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices")));

    assertEquals("", MailServiceImpl.resolveFrom("", smtpConfiguration));
    assertEquals("", MailServiceImpl.resolveFrom(null, smtpConfiguration));
  }

  @Test
  public void resolveBcc_usesIdentityWithNameFormattedAsRfc5322() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices")));

    assertEquals(List.of("\"Library Notices\" <library-notices@folio.org>"),
      MailServiceImpl.resolveBcc(List.of("library-notices@folio.org"), smtpConfiguration));
  }

  @Test
  public void resolveBcc_usesAddressOnlyWhenIdentityHasNoName() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("circulation@folio.org")));

    assertEquals(List.of("circulation@folio.org"),
      MailServiceImpl.resolveBcc(List.of("circulation@folio.org"), smtpConfiguration));
  }

  @Test
  public void resolveBcc_resolvesEachAddress() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices"),
      new Identity().withAddress("circulation@folio.org")));

    assertEquals(
      List.of("\"Library Notices\" <library-notices@folio.org>", "circulation@folio.org",
        "other@folio.org"),
      MailServiceImpl.resolveBcc(
        List.of("library-notices@folio.org", "circulation@folio.org", "other@folio.org"),
        smtpConfiguration));
  }

  @Test
  public void resolveBcc_returnsOriginalBccWhenNoIdentityMatches() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices")));

    assertEquals(List.of("other@folio.org", "another@folio.org"),
      MailServiceImpl.resolveBcc(List.of("other@folio.org", "another@folio.org"),
        smtpConfiguration));
  }

  @Test
  public void resolveBcc_returnsOriginalBccWhenIdentitiesAreEmpty() {
    assertEquals(List.of("bcc@folio.org"),
      MailServiceImpl.resolveBcc(List.of("bcc@folio.org"), new SmtpConfiguration()));
  }

  @Test
  public void resolveBcc_returnsEmptyListWhenBccIsBlank() {
    var smtpConfiguration = new SmtpConfiguration().withIdentities(List.of(
      new Identity().withAddress("library-notices@folio.org").withName("Library Notices")));

    assertEquals(List.of(), MailServiceImpl.resolveBcc(List.of(), smtpConfiguration));
    assertEquals(List.of(), MailServiceImpl.resolveBcc(null, smtpConfiguration));
  }

  @Test
  public void getMailMessage_worksWithSesConfiguration() {
    var sesConfiguration = new SesConfiguration()
      .withIdentities(List.of(
        new Identity().withAddress("library-notices@folio.org").withName("Library Notices")))
      .withEmailHeaders(List.of(new EmailHeader().withName("X-Env").withValue("test")));
    var email = new EmailEntity()
      .withNotificationId("1")
      .withTo("recipient@folio.org")
      .withFrom("library-notices@folio.org")
      .withBcc(List.of("library-notices@folio.org"))
      .withHeader("Subject")
      .withBody("Body")
      .withOutputFormat(MediaType.TEXT_PLAIN);

    var message = MailServiceImpl.getMailMessage(email, sesConfiguration);

    String expected = "\"Library Notices\" <library-notices@folio.org>";
    assertEquals(expected, message.getFrom());
    assertEquals(List.of(expected), message.getBcc());
    assertEquals("test", message.getHeaders().get("X-Env"));
  }

  @Test
  public void sendEmail_shouldReturnFailedFuture_whenEmailJsonIsInvalid(TestContext context) {
    SmtpConfiguration smtpConfiguration = buildSmtpConfiguration("user", "pws", "localhost",
      2500, AUTH_METHODS);

    JsonObject invalidEmailJson = new JsonObject()
      .put("invalidField", "invalidValue");

    var mailServiceImpl = new MailServiceImpl(Vertx.vertx());
    mailServiceImpl.sendEmail(TENANT_ID, smtpEnvelope(smtpConfiguration), invalidEmailJson)
      .onComplete(context.asyncAssertFailure(error -> {
        assertThat(error, is(notNullValue()));
        context.assertTrue(error.getMessage() != null || error.getMessage().isEmpty());
      }));
  }

  @Test
  public void sendEmail_sesChannel_usesSesSender(TestContext context) {
    var sesConfiguration = new SesConfiguration().withRegion("us-east-1").withFrom("noreply@folio.org");
    var email = buildEmail();
    var emailJson = mapFrom(email);
    var sesSender = mock(SesMailSender.class);
    var mailClientProvider = mock(MailClientProvider.class);
    when(sesSender.send(eq(TENANT_ID), any(MailMessage.class), eq(sesConfiguration)))
      .thenReturn(Future.succeededFuture("message-id"));

    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);
    var envelope = new ChannelConfiguration(DeliveryChannel.Channel.SES, sesConfiguration).toJson();

    service.sendEmail(TENANT_ID, envelope, emailJson)
      .onComplete(context.asyncAssertSuccess(result -> {
        assertEquals(emailJson, result);
        var captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(sesSender).send(eq(TENANT_ID), captor.capture(), eq(sesConfiguration));
        var expected = MailServiceImpl.getMailMessage(email, sesConfiguration);
        assertEquals(expected.toJson(), captor.getValue().toJson());
        verifyNoInteractions(mailClientProvider);
      }));
  }

  @Test
  public void sendEmail_sesFailure_propagatesMessage(TestContext context) {
    var sesConfiguration = new SesConfiguration().withRegion("us-east-1");
    var sesSender = mock(SesMailSender.class);
    when(sesSender.send(eq(TENANT_ID), any(MailMessage.class), eq(sesConfiguration)))
      .thenReturn(Future.failedFuture(new IllegalStateException("MessageRejected: not verified")));

    var service = new MailServiceImpl(Vertx.vertx(), mock(MailClientProvider.class), sesSender);
    var envelope = new ChannelConfiguration(DeliveryChannel.Channel.SES, sesConfiguration).toJson();

    service.sendEmail(TENANT_ID, envelope, mapFrom(buildEmail()))
      .onComplete(context.asyncAssertFailure(error ->
        assertEquals("MessageRejected: not verified", error.getMessage())));
  }

  @Test
  public void sendEmail_unknownChannel_failsWithoutSmtpFallback(TestContext context) {
    var sesSender = mock(SesMailSender.class);
    var mailClientProvider = mock(MailClientProvider.class);
    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);
    var envelope = new JsonObject().put("channel", "PIGEON").put("configuration", new JsonObject());

    service.sendEmail(TENANT_ID, envelope, mapFrom(buildEmail()))
      .onComplete(context.asyncAssertFailure(error -> {
        assertEquals("Unknown delivery channel: PIGEON", error.getMessage());
        verifyNoInteractions(mailClientProvider, sesSender);
      }));
  }

  @Test
  public void sendEmail_missingChannel_failsWithoutSmtpFallback(TestContext context) {
    var sesSender = mock(SesMailSender.class);
    var mailClientProvider = mock(MailClientProvider.class);
    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);
    var bareSmtp = mapFrom(buildSmtpConfiguration("user", "pws", "localhost", 2500, AUTH_METHODS));

    service.sendEmail(TENANT_ID, bareSmtp, mapFrom(buildEmail()))
      .onComplete(context.asyncAssertFailure(error -> {
        assertEquals("Unknown delivery channel: null", error.getMessage());
        verifyNoInteractions(mailClientProvider, sesSender);
      }));
  }

  @Test
  public void sendEmail_smtpChannel_usesMailClientNotSes(TestContext context) {
    var smtpConfiguration = buildSmtpConfiguration("user", "pws", "localhost", 2500, AUTH_METHODS);
    var emailJson = mapFrom(buildEmail());
    var mailClient = mock(MailClient.class);
    var mailClientProvider = mock(MailClientProvider.class);
    var sesSender = mock(SesMailSender.class);
    when(mailClientProvider.get(eq(TENANT_ID), eq(smtpConfiguration)))
      .thenReturn(Future.succeededFuture(mailClient));
    when(mailClient.sendMail(any(MailMessage.class)))
      .thenReturn(Future.succeededFuture(new MailResult()));

    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);

    service.sendEmail(TENANT_ID, smtpEnvelope(smtpConfiguration), emailJson)
      .onComplete(context.asyncAssertSuccess(result -> {
        assertEquals(emailJson, result);
        verify(mailClient).sendMail(any(MailMessage.class));
        verifyNoInteractions(sesSender);
      }));
  }

  @Test
  public void sendEmail_smtpFailure_failsAndDoesNotUseSes(TestContext context) {
    var smtpConfiguration = buildSmtpConfiguration("user", "pws", "localhost", 2500, AUTH_METHODS);
    var mailClient = mock(MailClient.class);
    var mailClientProvider = mock(MailClientProvider.class);
    var sesSender = mock(SesMailSender.class);
    when(mailClientProvider.get(eq(TENANT_ID), eq(smtpConfiguration)))
      .thenReturn(Future.succeededFuture(mailClient));
    when(mailClient.sendMail(any(MailMessage.class)))
      .thenReturn(Future.failedFuture(new IllegalStateException("smtp down")));

    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);

    service.sendEmail(TENANT_ID, smtpEnvelope(smtpConfiguration), mapFrom(buildEmail()))
      .onComplete(context.asyncAssertFailure(error -> {
        assertEquals("smtp down", error.getMessage());
        verifyNoInteractions(sesSender);
      }));
  }

  @Test
  public void sendEmail_sesChannel_missingConfiguration_failsWithoutSending(TestContext context) {
    var sesSender = mock(SesMailSender.class);
    var mailClientProvider = mock(MailClientProvider.class);
    var service = new MailServiceImpl(Vertx.vertx(), mailClientProvider, sesSender);
    var envelope = new JsonObject().put("channel", "SES");

    service.sendEmail(TENANT_ID, envelope, mapFrom(buildEmail()))
      .onComplete(context.asyncAssertFailure(error -> {
        assertEquals("Delivery channel configuration is not specified", error.getMessage());
        verifyNoInteractions(mailClientProvider, sesSender);
      }));
  }

  private static JsonObject smtpEnvelope(SmtpConfiguration smtpConfiguration) {
    return new ChannelConfiguration(DeliveryChannel.Channel.SMTP, smtpConfiguration).toJson();
  }

  private static EmailEntity buildEmail() {
    return new EmailEntity()
      .withNotificationId("1")
      .withTo("recipient@folio.org")
      .withFrom("sender@folio.org")
      .withHeader("Subject")
      .withBody("Body")
      .withOutputFormat(MediaType.TEXT_PLAIN);
  }
}
