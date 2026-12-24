
Zorka Agent & Zorka Spy
=======================

Zorka is a programmable general purpose monitoring agent for Java applications. It features
bytecode instrumentation and is capable of tracing (profiling) production environments.
It is designed to integrate seamlessly your Java applications with popular monitoring systems.

For more information see [Zorka project page](http://zorka.io).

Repository layout
-----------------

| Directory | Contents |
|---|---|
| `agent/` | the Zorka agent modules (Java 8 bytecode) and the distribution |
| `shared/` | libraries shared by agent and backend: `zorka-slf4j`, `zorka-common` |
| `backend/` | zico, the trace collector and web console, see [backend/README.md](backend/README.md) |
| `samples/` | sample applications: [annotated-orders-app](samples/annotated-orders-app/README.md) |
| `docs/dev/` | developer documentation, e.g. [docs/dev/files-format.md](docs/dev/files-format.md) |

Build
-----

Requires JDK 21; the Maven Wrapper downloads Maven.

```sh
./mvnw verify                  # builds and tests agent, shared libraries and backend
./mvnw package -DskipTests     # builds the artifacts only
```

Artifacts: `agent/zorka-dist/target/zorka-3.0.0-SNAPSHOT.zip` (agent distribution) and
`backend/zico-app/target/zico.jar` (zico).

End-to-end tests (real applications, Elasticsearch in Docker) live in the separate `zorka-e2e` repository.

Documentation
-------------

User documentation lives in `docs/` as markdown; `python3 docs/build.py` renders it to `docs/target/html/` (`-o DIR`
for another place; Python 3 standard library only). To install the collector, see
[Installing ZICO 3.x collector](docs/install/monitor/zico3.md). To trace and measure your own code with
`zorka-annotations`, see [the guide](docs/ANNOTATIONS_GUIDE.md) and [the reference manual](docs/ANNOTATIONS_REF.md).

License
-------

GNU General Public License v3.0, see [COPYING](COPYING). `agent/zorka-annotations`, which is compiled into applications, is
under the Apache License 2.0, see [its LICENSE](agent/zorka-annotations/LICENSE).
