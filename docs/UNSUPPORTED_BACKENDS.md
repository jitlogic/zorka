# Unsupported backends

The agent supports only backends whose container image anyone can pull and start without a login, an account or a paid
licence (ADR "Only backends with freely available container images are supported"). A backend that fails this check is
listed under "Unsupported" and gets no probe tests, no e2e stack and no claim of support. A backend that passes is
listed under "Pullable without login" with the way it accepts its licence.

Check a backend with an anonymous pull, using an empty client config so that no stored credentials or credential
helpers apply:

```
DOCKER_CONFIG=$(mktemp -d) docker pull <image reference>
docker image inspect --format '{{index .RepoDigests 0}}' <image reference>
```

Each Probe Group family adds one row per backend it checks, to one of the two tables below, with the UTC date and the
exact command. A failure caused by the network, a rate limit or a full disk is retried and never becomes a row. Probe
Group pages name this file as code (`docs/UNSUPPORTED_BACKENDS.md`) and do not link to it.

## Unsupported

| Backend | Probe Group | Why (registry, login, licence) | Checked (date, image reference, command) | What would make it supported |
|---|---|---|---|---|
| SAP ASE (Sybase) | `jdbc` | SAP publishes no container image of ASE. Docker Hub has only third-party images of Sybase ASE (for example `i3cd/sybase`, `unetman/sybase`), which SAP does not publish. `saplabs` (SAP's Docker Hub publisher) lists `hanaexpress` and `hanaexpressxsa`, no ASE. | 2026-12-19, no image reference (nothing to pull); `DOCKER_CONFIG=$(mktemp -d) docker search --limit 100 sybase` and `DOCKER_CONFIG=$(mktemp -d) docker search --limit 100 saplabs` | SAP publishing an ASE image that anyone can pull and start without a login and without a paid licence. |
| LocalStack (AWS emulation) | none: the AWS SQS and SNS clients are not instrumented | Starting `localstack/localstack` without a token exits at once with code 55: `License activation failed!` / `Reason: No credentials were found in the environment. Please set the LOCALSTACK_AUTH_TOKEN variable to a valid auth token.` The pull itself works (digest `localstack/localstack@sha256:f059040ff2411b452c1970e7f2ec4cb6e790e3db1b983031f8776018d770042e`, LocalStack 2026.12.0); a token is required since 2026.03. | 2026-12-19, `localstack/localstack:latest`; `DOCKER_CONFIG=$(mktemp -d) docker pull localstack/localstack:latest` (exit 0), then `timeout 120 docker run --rm --name zorka-ls-check localstack/localstack:latest` (exit 55) | LocalStack running without `LOCALSTACK_AUTH_TOKEN` (or a free image under a licence that needs no account), or an instrumented AWS client that a free emulator can serve. |
| Kerberos KDC (MIT krb5, Heimdal) | `security` | Neither MIT nor Heimdal publishes a KDC image, and Docker Hub has no official one: the search for official images returns an empty list. The images named `kerberos/*` belong to a video surveillance product. The Probe `SECURITY_KERBEROS_VALIDATE` is unit-tested on fakes. | 2026-12-22, no image reference (nothing to pull); `DOCKER_CONFIG=$(mktemp -d) docker search --filter is-official=true kerberos` (exit 0, no row) | An official KDC image, or one that MIT or Heimdal publishes, that anyone can pull and start without a login. |

## Pullable without login

| Backend | Image (reference and digest) | Checked (date, command) | Licence acceptance (environment variable or start argument, or "none") |
|---|---|---|---|
| PostgreSQL | `postgres:19.0`, `postgres@sha256:a3b48114862b375a73475637947e96ac529f8833eb805f85e9b3c7257e5f03e8` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull postgres:19.0` (exit 0) | none |
| MySQL | `mysql:9.7.4`, `mysql@sha256:5f4a2cb7e07ec00c119d129fea05b4f6013017ff1967eec9754c33dbb076be96` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull mysql:9.7.4` (exit 0) | none |
| MariaDB | `mariadb:12.3.4`, `mariadb@sha256:b34e1f2b9d369e43e98f3345357ad009bbbe05ccba97c83f1ee616b6f614d021` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull mariadb:12.3.4` (exit 0) | none |
| Microsoft SQL Server (Developer) | `mcr.microsoft.com/mssql/server:2022-CU28-GDR1-ubuntu-22.04`, `mcr.microsoft.com/mssql/server@sha256:aa8b3d8c1fcfbc2613c30c9f47df4cdb83cca7d1af3793809be23d9268dc8aff` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull mcr.microsoft.com/mssql/server:2022-CU28-GDR1-ubuntu-22.04` (exit 0) | environment variable `ACCEPT_EULA=Y` |
| Firebird | `firebirdsql/firebird:5.0.4`, `firebirdsql/firebird@sha256:f3544a24d9dfec32ae58ad29445bf772c8bbc33a6583f62c444bd7bb4b5793cf` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull firebirdsql/firebird:5.0.4` (exit 0) | none |
| SAP HANA express | `saplabs/hanaexpress:2.00.089.06.20261109.1`, `saplabs/hanaexpress@sha256:fbecc062e878f31f56804c73c7d6ecee139330df0e41c7762d058c58c89fbd24` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull saplabs/hanaexpress:2.00.089.06.20261109.1` (exit 0) | start argument `--agree-to-sap-license` |
| IBM Db2 (Community) | `icr.io/db2_community/db2:12.1.6.0`, `icr.io/db2_community/db2@sha256:394fc08a7cf6be388e1740a26983fc01325a61718f85f307b14074d2d4ebb938` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull icr.io/db2_community/db2:12.1.6.0` (exit 0) | environment variable `LICENSE=accept` |
| IBM Informix Developer | `icr.io/informix/informix-developer-database:15.0.1.0.3`, `icr.io/informix/informix-developer-database@sha256:8202d69ba5674df4b13140d5121dd11b7b26b28dc60119b7e8f87e533e538ba1` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull icr.io/informix/informix-developer-database:15.0.1.0.3` (exit 0) | environment variable `LICENSE=accept` |
| Oracle Database Free (official) | `container-registry.oracle.com/database/free:23.26.4.0`, `container-registry.oracle.com/database/free@sha256:f5a1791bf5628fd1a97e07584ff5ac5537da5021c23e70f5083f48c8fcd6476e` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull container-registry.oracle.com/database/free:23.26.4.0` (exit 0; the pull took about 5 minutes) | none |
| Apache Kafka | `apache/kafka:4.4.0`, `apache/kafka@sha256:833b867a9585a141da455dc2b57431c65cbccb27f11c91f694444cca9f777e0f` | 2026-12-21, `DOCKER_CONFIG=$(mktemp -d) docker pull apache/kafka:4.4.0` (exit 0; the image was already local, the registry answered "up to date") | none |
| RabbitMQ (management) | `rabbitmq:4.4.2-management`, `rabbitmq@sha256:55a4d0c7057da93a9888eaba861745a673c863b6fd161e2bb01f0de4802c1df5` | 2026-12-21, `DOCKER_CONFIG=$(mktemp -d) docker pull rabbitmq:4.4.2-management` (exit 0; already local, "up to date") | none |
| Apache ActiveMQ Artemis | `apache/activemq-artemis:2.44.0`, `apache/activemq-artemis@sha256:0305c26f19eda00c0506d0953cfe265600a72ac1b17f7934412120c01a595cff` | 2026-12-21, `DOCKER_CONFIG=$(mktemp -d) docker pull apache/activemq-artemis:2.44.0` (exit 0; already local, "up to date") | none (the e2e stack sets `ARTEMIS_USER` and `ARTEMIS_PASSWORD`, an account of the broker, not a login) |
| Apache ActiveMQ Classic | `apache/activemq-classic:6.2.0`, `apache/activemq-classic@sha256:992bc29a8459f6772ff14d168a8b011c9cde7a769ec01d72788c9cc4e9229564` | 2026-12-21, `DOCKER_CONFIG=$(mktemp -d) docker pull apache/activemq-classic:6.2.0` (exit 0; already local, "up to date") | none |
| Apache Pulsar | `apachepulsar/pulsar:4.0.14`, `apachepulsar/pulsar@sha256:d404b4db9b809cd4e8b65fc2120a97dbc024c222fc2d53041d900c7d5a5f1f2d` | 2026-12-21, `DOCKER_CONFIG=$(mktemp -d) docker pull apachepulsar/pulsar:4.0.14` (exit 0; already local, "up to date") | none |
| Keycloak | `quay.io/keycloak/keycloak:26.8.4`, `quay.io/keycloak/keycloak@sha256:2fb894a2f22d48cecaf538fa7c552e6cbd8958dbd4f39f5c2718fbdf37778b17` | 2026-12-22, `DOCKER_CONFIG=$(mktemp -d) docker pull quay.io/keycloak/keycloak:26.8.4` (exit 0) | none |
| Apereo CAS server | `apereo/cas:7.3.10`, `apereo/cas@sha256:a6a0c673670c6b1ce1ebc62b2b76adfd7a7462e121afb329e1456cdd04d24dd4` | 2026-12-22, `DOCKER_CONFIG=$(mktemp -d) docker pull apereo/cas:7.3.10` (exit 0) | none |
| Redis | `redis:8.12.2`, `redis@sha256:1a83f8503a70bf0197c8a1dbf96a12ade5954714e9170955cc6e9159431b7a71` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull redis:8.12.2` (exit 0) | none |
| MongoDB | `mongo:9.0.9`, `mongo@sha256:798193aa1672bb8afd04afd2d1cca5db88e9f2f4a269215e984fbb9ecebcdee5` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull mongo:9.0.9` (exit 0) | none |
| Apache Cassandra | `cassandra:5.0.9`, `cassandra@sha256:f65a731d1f9cb554205ef5af05ee62b7607076b4b63e4606f52319e84b53db6f` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull cassandra:5.0.9` (exit 0) | none |
| Hazelcast | `hazelcast/hazelcast:5.7.0`, `hazelcast/hazelcast@sha256:f086bf0ecb23fcb2e9a516e337e51018156b89df41543ab768b8468ab281ad67` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull hazelcast/hazelcast:5.7.0` (exit 0) | none (the community image needs no licence key) |
| Infinispan Server | `infinispan/server:16.3.3`, `infinispan/server@sha256:fa558bab7c2f83d9a6bcc0ed88281f45850d4bf66b4aa5fa1051dbd12e23c52c` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull infinispan/server:16.3.3` (exit 0) | none (the e2e stack sets `USER` and `PASS`, an account of the server, not a login) |
| Couchbase Server (Community) | `couchbase:community-8.0.2`, `couchbase@sha256:bf950912e79995054b6db68d6db8bd7c83dba9ca1559df4bcbf29f2e5ba39336` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull couchbase:community-8.0.2` (exit 0) | none |
| Elasticsearch 8 (server, basic licence) | `docker.elastic.co/elasticsearch/elasticsearch:8.19.26`, `docker.elastic.co/elasticsearch/elasticsearch@sha256:d71769f4e1145dca3794a04ddcd67e12f1299048b3232025e55feda799904a5d` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull docker.elastic.co/elasticsearch/elasticsearch:8.19.26` (exit 0) | none (Elastic License 2.0 applies without a flag; the e2e stack sets `discovery.type=single-node` and `xpack.security.enabled=false`) |
| Elasticsearch 9 (server, basic licence) | `docker.elastic.co/elasticsearch/elasticsearch:9.6.0`, `docker.elastic.co/elasticsearch/elasticsearch@sha256:af6b869f3145a0f58406a780a6a212e50f54ab52f7eee94b402790d45858cb17` | 2026-12-23, `DOCKER_CONFIG=$(mktemp -d) docker pull docker.elastic.co/elasticsearch/elasticsearch:9.6.0` (exit 0) | none (Elastic License 2.0 applies without a flag; the e2e stack sets `discovery.type=single-node` and `xpack.security.enabled=false`) |
| Neo4j (Community) | `neo4j:2026.11.0-community`, `neo4j@sha256:cc4a557fe6ca37e102b27f2955cacc761d5eb7429d1c7d44da85f3cf28f80fea` | 2026-12-24, `DOCKER_CONFIG=$(mktemp -d) docker pull neo4j:2026.11.0-community` (exit 0) | none (GPLv3, no licence key; the e2e stack sets `NEO4J_AUTH`, an account of the server, not a login) |
| Eclipse Mosquitto | `eclipse-mosquitto:2.1.4-alpine`, `eclipse-mosquitto@sha256:fa12172a051310efe5bcb7a6a11b77bd5faacb82cbacd7742aa758bf024fd8e4` | 2026-12-24, `DOCKER_CONFIG=$(mktemp -d) docker pull eclipse-mosquitto:2.1.4-alpine` (exit 0; already local, "up to date") | none (the e2e stack starts it with a `mosquitto.conf` that sets `allow_anonymous true`) |
| HiveMQ CE | `hivemq/hivemq-ce:2026.6`, `hivemq/hivemq-ce@sha256:a9b6cc65d486a8ec9db972099145cf87936b44c2a24821b068d13b6d6128ebb1` | 2026-12-24, `DOCKER_CONFIG=$(mktemp -d) docker pull hivemq/hivemq-ce:2026.6` (exit 0; already local, "up to date") | none (Apache License 2.0) |
| GreenMail | `greenmail/standalone:2.1.18`, `greenmail/standalone@sha256:11ba29c211422f2fcceeec22b963fa7cec888a6737a754bfefaf45ea5098a73a` | 2026-12-24, `DOCKER_CONFIG=$(mktemp -d) docker pull greenmail/standalone:2.1.18` (exit 0; already local, "up to date") | none (the e2e stack sets `GREENMAIL_OPTS`, with authentication disabled) |

Notes:

- Pull success is not a statement about the start: HANA express needs about 8 GB of RAM; Db2 and Informix need about 4
  cores and 16 GB of RAM, and Db2 starts only with `--privileged`. These are size needs, not a verdict, and they belong
  to the e2e stack of the family that uses the image.
- The licence acceptance of HANA, Db2 and Informix happens at container start, not at the pull; it is non-interactive
  and needs no account.
- `gvenzl/oracle-free` was not pulled: the official Oracle image is pullable.
