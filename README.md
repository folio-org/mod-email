# mod-email

Copyright (C) 2018-2023 The Open Library Foundation

This software is distributed under the terms of the Apache License,
Version 2.0. See the file "[LICENSE](LICENSE)" for more information.

<!-- ../../okapi/doc/md2toc -l 2 -h 4 README.md -->

## Goal

`mod-email` provides an API for delivering email messages.

## Configuration

For email delivery `mod-email` uses either an external SMTP server (default) or Amazon SES. The channel is
selected per tenant, see [Delivery channels](#delivery-channels); to send through SES follow
[Enabling SES](#enabling-ses).

The configuration of both channels is stored by `mod-email` in its own database using local settings API with
interface: `email.settings`. The module provides CRUD API for managing it.
The SMTP configuration is retrieved in the following order (migration to `mod-email` own settings storage):

1. Settings storage with `email.settings` interface (preferred way).
2. **[deprecated]** SMTP configuration storage with interface: `smtpConfiguration` .
3. **[deprecated]** `mod-configuration` module .

### Supported configuration parameters

| mod-email parameter | mod-configuration parameter | Required | DESCRIPTION                                                                                                                                                                                                                                 | EXAMPLES                       |
|---------------------|-----------------------------|:---------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------|
| host                | EMAIL_SMTP_HOST             | true     | the hostname of the smtp server                                                                                                                                                                                                             | 'localhost'                    |
| port                | EMAIL_SMTP_PORT             | true     | the port of the smtp server                                                                                                                                                                                                                 | 502                            |
| loginOption         | EMAIL_SMTP_LOGIN_OPTION     | false    | the login mode for the connection                                                                                                                                                                                                           | DISABLED, OPTIONAL or REQUIRED |
| trustAll            | EMAIL_TRUST_ALL             | false    | trust all certificates on ssl connect                                                                                                                                                                                                       | true or false                  |
| ssl                 | EMAIL_SMTP_SSL              | false    | sslOnConnect mode for the connection                                                                                                                                                                                                        | true or false                  |
| startTlsOptions     | EMAIL_START_TLS_OPTIONS     | false    | TLS security mode for the connection                                                                                                                                                                                                        | DISABLED, OPTIONAL or REQUIRED |
| username            | EMAIL_USERNAME              | true     | the username for the login                                                                                                                                                                                                                  | 'login'                        |
| password            | EMAIL_PASSWORD              | true     | the password for the login                                                                                                                                                                                                                  | 'password'                     |
| from                | EMAIL_FROM                  | false    | Default sender address used when the email request has no 'from' field.                                                                                                                                                                     | noreply@folio.org              |
| identities          |                             | false    | When `EmailEntity.from` matches an identity's `address`, that identity is applied to the From header (including its optional display name). The same resolution is applied to each address in `EmailEntity.bcc`. Addresses must be unique. | [see configuration example](#configuration-using-emailsettings-interface) |
| authMethods         | AUTH_METHODS                | false    | authentication methods                                                                                                                                                                                                                      | 'CRAM-MD5 LOGIN PLAIN'         |
| expirationHours     |                             | false    | Messages which are older than expiration hours are considered as expired and gets deleted. Default value will be 24 hours                                                                                                                   | 12                             |
| idleTimeout         |                             | false    | Idle timeout for SMTP connection in seconds. Default value is 0                                                                                                                                                                             | 25                             |
| connectTimeout      |                             | false    | Connect timeout for SMTP connection in seconds. Default value is 0                                                                                                                                                                          | 25                             |

### Additional module environment variables

| Name                       |   Default value   | Description                                             |
|:---------------------------|:-----------------:|:--------------------------------------------------------|
| MAIL_DELIVERY_SEND_TIMEOUT |       30000       | EventBus send timeout in milliseconds for mail delivery |


### Configuration using `email.settings` interface

This method of configuration is preferred.

Required parameters:
* `key = "smtp-configuration"`
* `scope = "mod-email"`
* `value.host`
* `value.port`
* `value.username`
* `value.password`

SMTP configuration (`GET /email/settings/{id}`) example:

```json
{
  "key": "smtp-configuration",
  "scope": "mod-email",
  "value": {
    "host": "example-host.com",
    "port": 587,
    "username": "example-username",
    "password": "example-password",
    "ssl": false,
    "trustAll": false,
    "loginOption": "NONE",
    "startTlsOptions": "OPTIONAL",
    "authMethods": "",
    "from": "noreply@folio.org",
    "idleTimeout": 0,
    "connectTimeout": 0,
    "_version": "1",
    "identities": [
      {
        "address": "noreply@folio.org",
        "name": "FOLIO Notifications"
      },
      {
        "address": "circulation@folio.org",
        "name": "Library Circulation"
      }
    ],
    "emailHeaders": [
      {
        "name": "Reply-To",
        "value": "noreply@folio.org"
      }
    ]
  }
}
```

> Note: `mod-email` validates value against SMTP configuration model and will reject invalid settings. Ensure required
> fields (host, port, username, password) are present and correctly formatted; invalid values will result in API
> validation errors.
> </br></br>
> Settings are versioned, so performing an update requires providing the next `_version` field value (optimistic locking).
> </br></br>
> When `EmailEntity.from` (the `from` field on a `POST /email` request) matches an identity's `address`,
> the From header is rendered as `"<name>" <address>` (e.g. `"FOLIO Notifications" <noreply@folio.org>`).
> If no identity matches, the request's `from` value is used as-is; if the request omits `from`, the
> configuration's top-level `from` is used. The same identity resolution applies to each address in
> `EmailEntity.bcc`.

## Delivery channels

`mod-email` can deliver messages through one of two channels, selected per tenant:

* `SMTP` - an external SMTP server (default, described above).
* `SES` - Amazon Simple Email Service (SES v2 API).

The channel is chosen with the `delivery-channel` setting and takes effect for the next delivery batch; no restart is needed.
Both channels share the same storage, status, retry and expiration behaviour. Expired messages are deleted according to `expirationHours` of the configuration of the active channel (default 24 hours when it is not set or the configuration cannot be resolved).

### Enabling SES

SES is off by default: a tenant without the `delivery-channel` setting keeps using SMTP. To switch a tenant to SES:

1. In AWS, verify the sender identity (address or domain) in SES in the target region, and get production access if the
   recipients are not verified (see [Sender identities and the SES sandbox](#sender-identities-and-the-ses-sandbox)).
2. In AWS, make sure the identity used by the `mod-email` pods (an existing IAM role or user) has the SES permissions from
   [IAM permissions](#iam-permissions); see [AWS credentials](#aws-credentials) for how the module picks up that identity.
   Nothing needs to be configured in `mod-email` for credentials.
3. In FOLIO, create the `ses-configuration` setting for the tenant (`POST /email/settings`, see
   [SES configuration parameters](#ses-configuration-parameters-ses-configuration)). All properties are optional, but
   either `region` or an SDK default region must be resolvable, and a sender must be known (`from` of the email request or
   of `ses-configuration`).
4. In FOLIO, create the `delivery-channel` setting with `{"channel": "SES"}` (`POST /email/settings`, see below).
   To switch back to SMTP, change it to `{"channel": "SMTP"}` (`PUT /email/settings/{id}`) or delete it.

The calling user needs the `email.settings.item.post` permission to create these settings (`email.settings.item.put` and
`email.settings.item.delete` to change or remove them; `email.settings.all` grants all of them). No new user permissions
were introduced for SES.

### Selecting the channel (`delivery-channel`)

Settings keys (all with `scope = "mod-email"`):

| Key                  | Value                                      | Notes                                                        |
|----------------------|--------------------------------------------|--------------------------------------------------------------|
| `smtp-configuration` | SMTP configuration (see above)             | Used when the channel is `SMTP`                              |
| `ses-configuration`  | SES configuration (see below)              | Used when the channel is `SES`                               |
| `delivery-channel`   | `{"channel": "SMTP"}` or `{"channel": "SES"}` | When the key is absent, the module uses `SMTP`            |

`delivery-channel` example (`POST /email/settings`):

```json
{
  "key": "delivery-channel",
  "scope": "mod-email",
  "value": {
    "channel": "SES"
  }
}
```

If `SES` is selected but the tenant has no `ses-configuration` setting, sending fails with HTTP 400 and the message
`SES delivery channel is selected but 'ses-configuration' setting is not found`; the email is stored with status
`FAILURE` and is retried later. The module never falls back to SMTP for a tenant that selected SES,
and nothing is read from `smtp-configuration` while `SES` is selected.

### SES configuration parameters (`ses-configuration`)

| Parameter            | Required | Description                                                                                                                                                                                                        | Examples                       |
|----------------------|:---------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------|
| region               | false    | AWS region. If absent, the AWS SDK default region resolution is used (see [Region](#region))                                                                                                                        | 'eu-central-1'                 |
| configurationSetName | false    | SES configuration set passed with every send request                                                                                                                                                               | 'my-configuration-set'         |
| from                 | false    | Default sender address used when the email request has no 'from' field. It is then resolved against identities like the 'from' of the request.                                                                                                            | noreply@folio.org              |
| identities           | false    | Same meaning as in the SMTP configuration: when `EmailEntity.from` matches an identity's `address`, that identity (with its optional display name) is applied to the From header; also applied to each `bcc` address. Addresses must be unique. | see example below              |
| emailHeaders         | false    | Custom email headers added to every message                                                                                                                                                                        | `Reply-To: noreply@folio.org`  |
| expirationHours      | false    | Messages which are older than expiration hours are considered as expired and get deleted. Default value is 24 hours                                                                                                | 12                             |

There are no host, port, credential, TLS or timeout settings: the module does not store AWS credentials. The settings value
is validated; unknown properties are rejected, and `region`, when present, must be a non-blank string.

`ses-configuration` example (`POST /email/settings`):

```json
{
  "key": "ses-configuration",
  "scope": "mod-email",
  "value": {
    "region": "eu-central-1",
    "configurationSetName": "folio-email",
    "from": "noreply@folio.org",
    "expirationHours": 24,
    "identities": [
      {
        "address": "noreply@folio.org",
        "name": "FOLIO Notifications"
      },
      {
        "address": "circulation@folio.org",
        "name": "Library Circulation"
      }
    ],
    "emailHeaders": [
      {
        "name": "Reply-To",
        "value": "noreply@folio.org"
      }
    ]
  }
}
```

### How messages are delivered through SES

* The message is built exactly as for SMTP (`from` and `bcc` identity resolution, `to`, subject, text or HTML body,
  attachments, configured `emailHeaders`) and sent as a raw MIME message (SES v2 `SendEmail` with raw content).
* The sender and the recipients are always passed to SES explicitly. `bcc` recipients are passed as envelope recipients only;
  the MIME message has no `Bcc` header.
* If the request has no `from` and `ses-configuration` has no `from`, the send fails with `'from' address is not specified`.
* SES errors (for example `Email address is not verified`) are stored in the `message` of the email, which gets status
  `FAILURE`, in the same way as SMTP errors.
* The envelope (`From`, `To`, `Cc`, `Bcc`) is passed to SES as bare addresses. The display name of a matching identity
  appears only in the headers of the MIME message.
* The AWS SDK call is limited to 25 seconds. The whole delivery, including the creation of the SES client (region and
  credentials resolution) and the encoding of the message, is limited by `MAIL_DELIVERY_SEND_TIMEOUT` (default 30 000 ms).
  Keep `MAIL_DELIVERY_SEND_TIMEOUT` well above 25 000 ms when SES is used. If it is lower, the event bus can time out and
  the email is stored as `FAILURE` and retried while SES may still accept the first attempt, which results in a duplicate
  (see [Duplicate email delivery](#duplicate-email-delivery-on-slow-or-unresponsive-smtp-servers)).

### AWS credentials

`mod-email` uses the default credentials provider chain of the AWS SDK for Java v2. The chain tries, in this order: JVM system
properties (`aws.accessKeyId`, `aws.secretAccessKey`), environment variables (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`),
web identity token, shared profile files, container credentials and the EC2 instance profile. No access keys are stored in
module settings.

The module bundles the SES v2, STS and Apache5 HTTP client modules of the SDK; the SDK `sso` module is not on the classpath.
The following credential sources work:

* JVM system properties and environment variables.
* Web identity tokens (`AWS_WEB_IDENTITY_TOKEN_FILE` with `AWS_ROLE_ARN`), in particular IAM roles for service accounts (IRSA)
  on Amazon EKS / Kubernetes. They are exchanged for temporary credentials through the AWS STS endpoint of the region, so the
  pod must be able to reach it.
* Container credentials, for example an ECS task role (`AWS_CONTAINER_CREDENTIALS_RELATIVE_URI` and similar variables).
* The EC2 instance profile (an IAM role attached to the EC2 instance).
* Shared profile files (`~/.aws/credentials`, `~/.aws/config`) whose profile holds static keys (`aws_access_key_id`,
  `aws_secret_access_key`), a `credential_process`, a `role_arn` with `source_profile` or `credential_source`, or a web
  identity token file.

The recommended setup on AWS is an IAM role: an IRSA role for the pod on EKS, a task role on ECS, or an instance profile on EC2.
If the pod has no usable role of its own, the chain falls through to the next source, typically the instance profile of the node.
The role named in the AWS error message of a failed send shows which identity was actually used.

SSO profiles (`sso_start_url`, `sso_session` and similar properties) do NOT work, because the SDK `sso` module is not bundled.
Supporting them requires adding the `software.amazon.awssdk:sso` dependency to the module build (`pom.xml`) and rebuilding the
module; this is not possible through configuration.

### Region

The `region` of `ses-configuration` is used when it is set. Otherwise the SDK default region resolution applies
(`AWS_REGION` environment variable, `aws.region` system property, shared profile, EC2 instance metadata). If no region can
be resolved, sending fails and the email is stored as `FAILURE`.

### Endpoint override

The module has no endpoint setting. The SDK-standard variables `AWS_ENDPOINT_URL_SESV2` (SES v2 only) and
`AWS_ENDPOINT_URL` (all services) override the endpoint, for example to use a local emulator or a VPC endpoint:

```
AWS_ENDPOINT_URL_SESV2=https://vpce-0123456789abcdef-abcdefgh.email.eu-central-1.vpce.amazonaws.com
```

### IAM permissions

The identity of the module (IAM role or user) needs both `ses:SendEmail` and `ses:SendRawEmail`. The module sends a raw MIME
message through the SES v2 `SendEmail` operation, and SES authorizes such a request against `ses:SendRawEmail` on the sender
identity. With only `ses:SendEmail` granted, sending fails with `User '...' is not authorized to perform 'ses:SendRawEmail'
on resource 'arn:aws:ses:<region>:<account>:identity/<sender>'` (HTTP 403).

For `SendEmail` the resource types are `identity` (required) and, optionally, `configuration-set` and `template`
(`template` is not used by `mod-email`). The Developer Guide states that, for policies that allow only email-sending actions,
`Resource` can be `*` to send from any identity in the account, or the ARNs of the permitted identities to restrict the
senders. Example policy:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["ses:SendEmail", "ses:SendRawEmail"],
      "Resource": [
        "arn:aws:ses:eu-central-1:123456789012:identity/folio.org",
        "arn:aws:ses:eu-central-1:123456789012:configuration-set/folio-email"
      ]
    }
  ]
}
```

The configuration set ARN is needed only when `configurationSetName` is configured.

### Sender identities and the SES sandbox

* The sender (`from` address, or its domain) must be a verified identity in SES in the region used. Otherwise SES rejects the
  message and the email is stored as `FAILURE`.
* New SES accounts are in the SES sandbox: mail can be sent only to verified recipients until production access is granted
  for the account.
* Managing identities, configuration sets, quotas and the sandbox is done in AWS, not in `mod-email`.

### Security considerations

All tenants of one `mod-email` deployment share the AWS identity of the module (the same AWS account and IAM role).
The module does not isolate tenants from each other on SES: any user who can write the `ses-configuration` and
`delivery-channel` settings of a tenant can select SES, choose the region and the configuration set, and send from any sender
identity that is verified in that AWS account (including identities that belong to other tenants). Mail is always sent with
the credentials of the module. Enable the SES channel only in deployments where all tenants are trusted.

### Why a blocking client

The module sends through the blocking AWS SDK v2 client (`SesV2Client`) with the Apache5 HTTP client, called on a Vert.x worker
thread (never on an event loop). The asynchronous client was not used because Vert.x 5.0.6 pins Netty `4.2.9.Final`, while
the SDK `netty-nio-client` targets Netty 4.1.x (`4.1.138.Final`) and only one Netty version can be on the classpath. Mixed
versions are reported to fail with `IllegalStateException: unexpected message type: LastHttpContent$1`
([aws-sdk-java-v2#7501](https://github.com/aws/aws-sdk-java-v2/issues/7501)). Netty 4.2 support in the SDK is tracked upstream
in [aws-sdk-java-v2#6757](https://github.com/aws/aws-sdk-java-v2/issues/6757) (pull request #6205 is open).

### Configuration using `mod-email`'s API (Deprecated)

This method of configuration is deprecated.

Required configuration parameters:
* Host
* Port
* User name
* Password

SMTP configuration (`GET /smtp-configuration/{id}`) example:
```
{
    "id": "d2db040b-3247-4b2b-8db4-5ef449e092ad",
    "host": "example-host.com",
    "port": 587,
    "username": "example-username",
    "password": "example-password",
    "ssl": false,
    "trustAll": false,
    "loginOption": "NONE",
    "startTlsOptions": "OPTIONAL",
    "authMethods": "",
    "from": "noreply@folio.org",
    "idleTimeout": 0,
    "connectTimeout": 0,
    "emailHeaders": [
        {
            "name": "Reply-To",
            "value": "noreply@folio.org"
        }
    ]
}
```

Use `GET /smtp-configuration` to get all configurations. It's forbidden to
create more than one configuration, but this call helps to find the ID of
the configuration entry to use it in `GET`, `PUT`, `DELETE` requests.

### Configuration using `mod-configuration` (deprecated)

This method of configuration is deprecated and needs to be avoided.

All SMTP configuration entries need their `module` field to be set to
`SMTP_SERVER`.

Module configuration example:

 ```
curl -X POST \
  http://localhost:9130/configurations/entries \
  -H 'Content-Type: application/json' \
  -H 'X-Okapi-Tenant: <tenant>' \
  -H 'x-okapi-token: <token>' \
  -d
    '{
      "module": "SMTP_SERVER",
      "configName": "smtp",
      "code": "EMAIL_SMTP_HOST",
      "description": "server smtp host",
      "default": true,
      "enabled": true,
      "value": "smtp.googlemail.com"
    }'
 ```

The example of request body with authentication methods configuration:

 ```
 {
     "module": "SMTP_SERVER",
     "configName": "smtp",
     "code": "AUTH_METHODS",
     "description": "Authentication methods",
     "default": true,
     "enabled": true,
     "value": "CRAM-MD5 LOGIN PLAIN"
 }
 ```

## Known Limitations

### Duplicate email delivery on slow or unresponsive SMTP servers

When the SMTP server is slow or temporarily unresponsive, `mod-email` may deliver the same email more than once.
This is a known architectural limitation with no current fix.

**How it happens:**

1. `mod-email` sends an email via the Vert.x EventBus (`mail-service.queue`).
2. The EventBus times out after `MAIL_DELIVERY_SEND_TIMEOUT` milliseconds (default: 30 000 ms), marks the email as
   `FAILURE` with `shouldRetry: true`, and schedules a retry.
3. However, the underlying Vert.x SMTP client operation is **not cancelled** — it continues running in the background.
4. Eventually the SMTP server responds and the first send succeeds (potentially minutes later).
5. Meanwhile, the retry attempt also succeeds, resulting in the recipient receiving the same email twice.

There is currently **no configuration option** that enforces a hard timeout on an in-progress SMTP send operation, 
and the EventBus-based architecture does **not guarantee at-most-once delivery**.

**Note:** `idleTimeout`, `connectTimeout`, and `MAIL_DELIVERY_SEND_TIMEOUT` do **not** guarantee that this problem
will be resolved.

## API

Module provides next API:

| METHOD | URL                      | DESCRIPTION                                              |
|--------|--------------------------|----------------------------------------------------------|
| POST   | /email                   | Push email to mod-email for sending message to recipient |
| GET    | /smtp-configuration      | Get all SMTP configurations                              |
| GET    | /smtp-configuration/{id} | Get SMTP configuration                                   |
| POST   | /smtp-configuration/{id} | Post SMTP configuration                                  |
| PUT    | /smtp-configuration/{id} | Put SMTP configuration                                   |
| DELETE | /smtp-configuration/{id} | Delete SMTP configuration                                |


## Compiling

```
   mvn install
```

See that it says "BUILD SUCCESS" near the end.

## Port

When running the jar file the module looks for the `http.port` and `port`
system property variables in this order, and uses the default 8081 as fallback. Example:

`java -Dhttp.port=8008 -jar target/mod-email-fat.jar`

The Docker container exposes port 8081.

## Docker
Build the docker container with:

* docker build -t mod-email .

Test that it runs with:

* docker run -t -i -p 8081:8081 mod-email

## Installing the module

Follow the guide of
[Deploying Modules](https://github.com/folio-org/okapi/blob/master/doc/guide.md#example-1-deploying-and-using-a-simple-module)
sections of the Okapi Guide and Reference, which describe the process in detail.

First of all you need a running Okapi instance.
(Note that [specifying](../README.md#setting-things-up) an explicit 'okapiurl' might be needed.)

```
   cd .../okapi
   java -jar okapi-core/target/okapi-core-fat.jar dev
```

We need to declare the module to Okapi:

```
curl -w '\n' -X POST -D -   \
   -H "Content-type: application/json"   \
   -d @target/ModuleDescriptor.json \
   http://localhost:9130/_/proxy/modules
```

That ModuleDescriptor tells Okapi what the module is called, what services it
provides, and how to deploy it.

## Deploying the module

Next we need to deploy the module. There is a deployment descriptor in
`target/DeploymentDescriptor.json`. It tells Okapi to start the module on 'localhost'.

Deploy it via Okapi discovery:

```
curl -w '\n' -D - -s \
  -X POST \
  -H "Content-type: application/json" \
  -d @target/DeploymentDescriptor.json  \
  http://localhost:9130/_/discovery/modules
```

Then we need to enable the module for the tenant:

```
curl -w '\n' -X POST -D -   \
    -H "Content-type: application/json"   \
    -d @target/TenantModuleDescriptor.json \
    http://localhost:9130/_/proxy/tenants/<tenant_name>/modules
```

## Additional information

### Issue tracker

See project [MODEMAIL](https://issues.folio.org/browse/MODEMAIL)
at the [FOLIO issue tracker](https://dev.folio.org/guidelines/issue-tracker/).

### ModuleDescriptor

See the built `target/ModuleDescriptor.json` for the interfaces that this module
requires and provides, the permissions, and the additional module metadata.

### API documentation

This module's [API documentation](https://dev.folio.org/reference/api/#mod-email).

### Code analysis

[SonarQube analysis](https://sonarcloud.io/dashboard?id=org.folio%3Amod-email).

### Download and configuration

The built artifacts for this module are available.
See [configuration](https://dev.folio.org/download/artifacts) for repository access,
and the [Docker image](https://hub.docker.com/r/folioorg/mod-email/).

