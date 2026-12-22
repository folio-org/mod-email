package org.folio.services.email.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.mail.MailAttachment;
import io.vertx.ext.mail.MailMessage;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.mail.Multipart;
import javax.mail.Session;
import javax.mail.internet.MimeMessage;
import org.folio.rest.jaxrs.model.SesConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;

@RunWith(VertxUnitRunner.class)
public class SesMailSenderTest {

  private static final String TENANT = "diku";
  private static final String FROM = "\"Library Notices\" <library-notices@folio.org>";

  private Vertx vertx;
  private SesClientProvider provider;
  private SesV2Client client;
  private SesMailSender sender;

  @Before
  public void setUp() {
    vertx = Vertx.vertx();
    provider = mock(SesClientProvider.class);
    client = mock(SesV2Client.class);
    sender = new SesMailSender(vertx, provider);
  }

  @After
  public void tearDown(TestContext context) {
    vertx.close().onComplete(context.asyncAssertSuccess());
  }

  @Test
  public void encode_producesParsableMime() throws Exception {
    var message = message()
      .setBcc(List.of("secret@folio.org"))
      .setAttachment(List.of(MailAttachment.create()
        .setName("data.bin")
        .setContentType("application/octet-stream")
        .setData(Buffer.buffer(new byte[] {1, 2, 3, 4}))));
    message.addHeader("X-Env", "test");

    var raw = SesMailSender.encode(message);

    var mime = new MimeMessage(Session.getInstance(new Properties()),
      new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    assertTrue(mime.getHeader("From")[0].contains("library-notices@folio.org"));
    assertEquals("to@folio.org", mime.getRecipients(MimeMessage.RecipientType.TO)[0].toString());
    assertEquals("\u00dcn\u00efcode", mime.getSubject());
    assertEquals("test", mime.getHeader("X-Env")[0]);
    assertNull(mime.getHeader("Bcc"));
    assertTrue(mime.getContent() instanceof Multipart);
    var attachments = 0;
    var multipart = (Multipart) mime.getContent();
    for (int i = 0; i < multipart.getCount(); i++) {
      if ("data.bin".equals(multipart.getBodyPart(i).getFileName())) {
        attachments++;
      }
    }
    assertEquals(1, attachments);
  }

  @Test
  public void encode_htmlBody_isEncodedAsHtml() throws Exception {
    var message = new MailMessage()
      .setFrom(FROM)
      .setTo(List.of("to@folio.org"))
      .setSubject("html")
      .setHtml("<b>hello</b>");

    var raw = SesMailSender.encode(message);

    var mime = new MimeMessage(Session.getInstance(new Properties()),
      new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    assertTrue(mime.getContentType().toLowerCase().startsWith("text/html"));
    assertTrue(mime.getContent().toString().contains("<b>hello</b>"));
  }

  @Test
  public void buildRequest_setsFromDestinationAndRaw() {
    var message = message().setBcc(List.of("bcc@folio.org"));

    var request = SesMailSender.buildRequest(message, "RAW-MIME", new SesConfiguration());

    assertEquals("library-notices@folio.org", request.fromEmailAddress());
    assertEquals(List.of("to@folio.org"), request.destination().toAddresses());
    assertEquals(List.of("bcc@folio.org"), request.destination().bccAddresses());
    assertEquals("RAW-MIME", request.content().raw().data().asUtf8String());
    assertNull(request.configurationSetName());

    var withSet = SesMailSender.buildRequest(message, "RAW-MIME",
      new SesConfiguration().withConfigurationSetName("my-set"));
    assertEquals("my-set", withSet.configurationSetName());
  }

  @Test
  public void buildRequest_includesCcRecipients() {
    var message = message().setCc(List.of("cc1@folio.org", "cc2@folio.org"));

    var request = SesMailSender.buildRequest(message, "RAW", new SesConfiguration());

    assertEquals(List.of("cc1@folio.org", "cc2@folio.org"), request.destination().ccAddresses());
  }

  @Test
  public void buildRequest_withoutOptionalRecipients_hasNoCcOrBcc() {
    var request = SesMailSender.buildRequest(message(), "RAW", new SesConfiguration());

    assertEquals(List.of("to@folio.org"), request.destination().toAddresses());
    assertTrue(request.destination().ccAddresses().isEmpty());
    assertTrue(request.destination().bccAddresses().isEmpty());
  }

  @Test
  public void buildRequest_blankConfigurationSetName_isNotSent() {
    var request = SesMailSender.buildRequest(message(), "RAW",
      new SesConfiguration().withConfigurationSetName("  "));

    assertNull(request.configurationSetName());
  }

  @Test
  public void buildRequest_envelopeUsesBareAddresses() {
    var message = message()
      .setTo(List.of("\"Reader, Jane\" <to@folio.org>", "plain@folio.org"))
      .setCc(List.of("\"Cc Person\" <cc@folio.org>"))
      .setBcc(List.of(FROM));

    var request = SesMailSender.buildRequest(message, "RAW", new SesConfiguration());

    assertEquals("library-notices@folio.org", request.fromEmailAddress());
    assertEquals(List.of("to@folio.org", "plain@folio.org"), request.destination().toAddresses());
    assertEquals(List.of("cc@folio.org"), request.destination().ccAddresses());
    assertEquals(List.of("library-notices@folio.org"), request.destination().bccAddresses());
  }

  @Test
  public void buildRequest_displayNameStaysInMimeHeaders() throws Exception {
    var message = message().setBcc(List.of(FROM));

    var raw = SesMailSender.encode(message);

    var mime = new MimeMessage(Session.getInstance(new Properties()),
      new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    assertTrue(mime.getHeader("From")[0].contains("Library Notices"));
  }

  @Test
  public void buildRequest_bareAddressWithoutAngleBrackets_isKept() {
    var request = SesMailSender.buildRequest(message().setFrom("  sender@folio.org "), "RAW",
      new SesConfiguration());

    assertEquals("sender@folio.org", request.fromEmailAddress());
  }

  @Test
  public void send_success_returnsMessageId(TestContext context) {
    var config = new SesConfiguration();
    when(provider.get(TENANT, config)).thenReturn(client);
    when(client.sendEmail(any(SendEmailRequest.class)))
      .thenReturn(SendEmailResponse.builder().messageId("m-1").build());

    sender.send(TENANT, message(), config)
      .onComplete(context.asyncAssertSuccess(id -> assertEquals("m-1", id)));
  }

  @Test
  public void send_sdkException_failsWithSdkMessage(TestContext context) {
    var config = new SesConfiguration();
    when(provider.get(TENANT, config)).thenReturn(client);
    when(client.sendEmail(any(SendEmailRequest.class)))
      .thenThrow(MessageRejectedException.builder().message("Email address is not verified.").build());

    sender.send(TENANT, message(), config)
      .onComplete(context.asyncAssertFailure(t ->
        assertTrue(t.getMessage(), t.getMessage().contains("Email address is not verified"))));
  }

  @Test
  public void send_blankFrom_failsBeforeSdkCall(TestContext context) {
    var config = new SesConfiguration();
    var message = message().setFrom(" ");

    sender.send(TENANT, message, config)
      .onComplete(context.asyncAssertFailure(t -> {
        assertEquals("'from' address is not specified", t.getMessage());
        verifyNoInteractions(client);
        verifyNoInteractions(provider);
      }));
  }

  @Test
  public void send_clientCreationFails_failsFuture(TestContext context) {
    var config = new SesConfiguration();
    when(provider.get(eq(TENANT), any(SesConfiguration.class)))
      .thenThrow(SdkClientException.create("Unable to load region"));

    sender.send(TENANT, message(), config)
      .onComplete(context.asyncAssertFailure(t -> {
        assertTrue(t.getMessage(), t.getMessage().contains("Unable to load region"));
        verifyNoInteractions(client);
      }));
  }

  @Test
  public void send_nullFrom_failsBeforeSdkCall(TestContext context) {
    var message = message().setFrom(null);

    sender.send(TENANT, message, new SesConfiguration())
      .onComplete(context.asyncAssertFailure(t -> {
        assertEquals("'from' address is not specified", t.getMessage());
        verifyNoInteractions(client);
        verifyNoInteractions(provider);
      }));
  }

  @Test
  public void send_passesConfigurationSetNameToSdk(TestContext context) {
    var config = new SesConfiguration().withConfigurationSetName("my-set");
    when(provider.get(TENANT, config)).thenReturn(client);
    when(client.sendEmail(any(SendEmailRequest.class)))
      .thenReturn(SendEmailResponse.builder().messageId("m-3").build());

    sender.send(TENANT, message(), config)
      .onComplete(context.asyncAssertSuccess(id -> {
        var captor = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(client).sendEmail(captor.capture());
        assertEquals("my-set", captor.getValue().configurationSetName());
      }));
  }

  @Test
  public void send_runsOffEventLoop(TestContext context) {
    var config = new SesConfiguration();
    var callerThread = new AtomicReference<String>();
    var sdkThread = new AtomicReference<String>();
    when(provider.get(TENANT, config)).thenReturn(client);
    when(client.sendEmail(any(SendEmailRequest.class))).thenAnswer(invocation -> {
      sdkThread.set(Thread.currentThread().getName());
      return SendEmailResponse.builder().messageId("m-2").build();
    });

    Async async = context.async();
    vertx.getOrCreateContext().runOnContext(v -> {
      callerThread.set(Thread.currentThread().getName());
      sender.send(TENANT, message(), config).onComplete(context.asyncAssertSuccess(id -> {
        assertTrue(callerThread.get(), callerThread.get().contains("eventloop"));
        assertNotNull(sdkThread.get());
        assertTrue(sdkThread.get(), sdkThread.get().startsWith("vert.x-worker-thread"));
        assertNotEquals(callerThread.get(), sdkThread.get());
        var captor = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(client).sendEmail(captor.capture());
        assertNotNull(captor.getValue().content().raw());
        async.complete();
      }));
    });
  }

  private static MailMessage message() {
    return new MailMessage()
      .setFrom(FROM)
      .setTo(List.of("to@folio.org"))
      .setSubject("\u00dcn\u00efcode")
      .setText("hello");
  }
}
