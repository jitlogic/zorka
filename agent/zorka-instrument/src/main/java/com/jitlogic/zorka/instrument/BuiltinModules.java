package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.agent.InitModule;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.annotations.AnnotationsModule;
import com.jitlogic.zorka.instrument.apache.ActiveMqModule;
import com.jitlogic.zorka.instrument.apache.Axis2Module;
import com.jitlogic.zorka.instrument.apache.CamelModule;
import com.jitlogic.zorka.instrument.apache.CatalinaModule;
import com.jitlogic.zorka.instrument.apache.CxfModule;
import com.jitlogic.zorka.instrument.apache.HttpClientModule;
import com.jitlogic.zorka.instrument.apache.TomcatModule;
import com.jitlogic.zorka.instrument.db.cache.CacheModule;
import com.jitlogic.zorka.instrument.db.cassandra.CassandraModule;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseModule;
import com.jitlogic.zorka.instrument.db.elasticsearch.ElasticsearchModule;
import com.jitlogic.zorka.instrument.db.hazelcast.HazelcastModule;
import com.jitlogic.zorka.instrument.db.infinispan.InfinispanModule;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;
import com.jitlogic.zorka.instrument.db.jpa.JpaModule;
import com.jitlogic.zorka.instrument.db.mongodb.MongoModule;
import com.jitlogic.zorka.instrument.db.mybatis.MybatisModule;
import com.jitlogic.zorka.instrument.db.neo4j.Neo4jModule;
import com.jitlogic.zorka.instrument.db.r2dbc.R2dbcModule;
import com.jitlogic.zorka.instrument.db.redis.RedisModule;
import com.jitlogic.zorka.instrument.db.springdata.SpringDataModule;
import com.jitlogic.zorka.instrument.db.springjdbc.SpringJdbcModule;
import com.jitlogic.zorka.instrument.db.springtx.SpringTxModule;
import com.jitlogic.zorka.instrument.ejb.EjbModule;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.JdkClientModule;
import com.jitlogic.zorka.instrument.http.JettyClientModule;
import com.jitlogic.zorka.instrument.http.OkHttpModule;
import com.jitlogic.zorka.instrument.http.SpringClientModule;
import com.jitlogic.zorka.instrument.http.SpringCodecModule;
import com.jitlogic.zorka.instrument.http.SpringMvcModule;
import com.jitlogic.zorka.instrument.jms.JmsModule;
import com.jitlogic.zorka.instrument.lang.ClojureModule;
import com.jitlogic.zorka.instrument.lang.GroovyModule;
import com.jitlogic.zorka.instrument.ldap.LdapModule;
import com.jitlogic.zorka.instrument.ldap.SpringLdapModule;
import com.jitlogic.zorka.instrument.libs.GraphQlModule;
import com.jitlogic.zorka.instrument.libs.GrpcModule;
import com.jitlogic.zorka.instrument.libs.HystrixModule;
import com.jitlogic.zorka.instrument.libs.JerseyModule;
import com.jitlogic.zorka.instrument.libs.QuartzModule;
import com.jitlogic.zorka.instrument.libs.RSocketModule;
import com.jitlogic.zorka.instrument.libs.Spring5Module;
import com.jitlogic.zorka.instrument.libs.SpringAiModule;
import com.jitlogic.zorka.instrument.libs.SpringModule;
import com.jitlogic.zorka.instrument.libs.SpringWsModule;
import com.jitlogic.zorka.instrument.libs.SslBundleModule;
import com.jitlogic.zorka.instrument.libs.UnboundidModule;
import com.jitlogic.zorka.instrument.libs.WebClientModule;
import com.jitlogic.zorka.instrument.libs.WebFluxModule;
import com.jitlogic.zorka.instrument.libs.WebSocketModule;
import com.jitlogic.zorka.instrument.libs.resilience4j.Resilience4jModule;
import com.jitlogic.zorka.instrument.logging.LoggingModule;
import com.jitlogic.zorka.instrument.mail.MailModule;
import com.jitlogic.zorka.instrument.messaging.amqp.AmqpModule;
import com.jitlogic.zorka.instrument.messaging.kafka.KafkaModule;
import com.jitlogic.zorka.instrument.messaging.pulsar.PulsarModule;
import com.jitlogic.zorka.instrument.messaging.rabbit.RabbitModule;
import com.jitlogic.zorka.instrument.rest.RestModule;
import com.jitlogic.zorka.instrument.security.SecurityModule;
import com.jitlogic.zorka.instrument.servers.GlassfishModule;
import com.jitlogic.zorka.instrument.servers.GrizzlyModule;
import com.jitlogic.zorka.instrument.servers.JbossEjbModule;
import com.jitlogic.zorka.instrument.servers.JettyModule;
import com.jitlogic.zorka.instrument.servers.UndertowModule;
import com.jitlogic.zorka.instrument.servers.WlsModule;
import com.jitlogic.zorka.instrument.soap.SoapModule;
import com.jitlogic.zorka.instrument.spring.async.AsyncModule;
import com.jitlogic.zorka.instrument.spring.batch.BatchModule;
import com.jitlogic.zorka.instrument.spring.cloud.CloudModule;
import com.jitlogic.zorka.instrument.spring.integration.IntegrationModule;
import com.jitlogic.zorka.instrument.spring.lifecycle.SpringLifecycleModule;
import com.jitlogic.zorka.instrument.spring.resilience.SpringResilienceModule;
import com.jitlogic.zorka.instrument.spring.scheduling.SchedulingModule;
import com.jitlogic.zorka.instrument.spring.startup.SpringStartupModule;
import com.jitlogic.zorka.instrument.spring.task.TaskModule;

/**
 * Catalog of the Modules built into the agent. {@code AgentMain} passes it to {@code AgentInstaller}.
 *
 * <p>An entry is one line, sorted by id: {@code ModuleCatalog.entry("<id>", "<Module class FQN>",
 * ctx -> new X(ctx), "<trigger>"...)}. The factory is a lambda (not {@code X::new}) so that {@code X} loads only
 * when the Module is created.</p>
 */
public final class BuiltinModules {

    private BuiltinModules() {
    }

    /** @return the built-in catalog; entries are listed in {@link ModuleCatalog#of} below */
    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            // entries go here, one per line, sorted by id
            ModuleCatalog.entry("annotations", "com.jitlogic.zorka.instrument.annotations.AnnotationsModule", ctx -> new AnnotationsModule(ctx)),
            ModuleCatalog.entry("apache/activemq", "com.jitlogic.zorka.instrument.apache.ActiveMqModule", ctx -> new ActiveMqModule(ctx), "org.apache.activemq"),
            ModuleCatalog.entry("apache/axis2", "com.jitlogic.zorka.instrument.apache.Axis2Module", ctx -> new Axis2Module(ctx), "org.apache.axis2"),
            ModuleCatalog.entry("apache/camel", "com.jitlogic.zorka.instrument.apache.CamelModule", ctx -> new CamelModule(ctx), "org.apache.camel"),
            ModuleCatalog.entry("apache/catalina", "com.jitlogic.zorka.instrument.apache.CatalinaModule", ctx -> new CatalinaModule(ctx), "org.apache.catalina", "org.apache.coyote"),
            ModuleCatalog.entry("apache/cxf", "com.jitlogic.zorka.instrument.apache.CxfModule", ctx -> new CxfModule(ctx), "org.apache.cxf"),
            ModuleCatalog.entry("apache/httpclient", "com.jitlogic.zorka.instrument.apache.HttpClientModule", ctx -> new HttpClientModule(ctx), "org.apache.commons.httpclient", "org.apache.http", "org.apache.hc.client5."),
            ModuleCatalog.entry("apache/tomcat", "com.jitlogic.zorka.instrument.apache.TomcatModule", ctx -> new TomcatModule(ctx), "org.apache.tomcat"),
            ModuleCatalog.entry("db/cache", "com.jitlogic.zorka.instrument.db.cache.CacheModule", ctx -> new CacheModule(ctx), "org.springframework.cache."),
            ModuleCatalog.entry("db/cassandra", "com.jitlogic.zorka.instrument.db.cassandra.CassandraModule", ctx -> new CassandraModule(ctx), "com.datastax.oss.driver", "org.springframework.data.cassandra"),
            ModuleCatalog.entry("db/couchbase", "com.jitlogic.zorka.instrument.db.couchbase.CouchbaseModule", ctx -> new CouchbaseModule(ctx), "com.couchbase.client", "org.springframework.data.couchbase"),
            ModuleCatalog.entry("db/elasticsearch", "com.jitlogic.zorka.instrument.db.elasticsearch.ElasticsearchModule", ctx -> new ElasticsearchModule(ctx), "co.elastic.clients", "org.elasticsearch.client", "org.springframework.data.elasticsearch"),
            ModuleCatalog.entry("db/hazelcast", "com.jitlogic.zorka.instrument.db.hazelcast.HazelcastModule", ctx -> new HazelcastModule(ctx), "com.hazelcast.client"),
            ModuleCatalog.entry("db/infinispan", "com.jitlogic.zorka.instrument.db.infinispan.InfinispanModule", ctx -> new InfinispanModule(ctx), "org.infinispan.client.hotrod"),
            ModuleCatalog.entry("db/jpa", "com.jitlogic.zorka.instrument.db.jpa.JpaModule", ctx -> new JpaModule(ctx), "jakarta.persistence", "javax.persistence", "org.hibernate"),
            ModuleCatalog.entry("db/mongodb", "com.jitlogic.zorka.instrument.db.mongodb.MongoModule", ctx -> new MongoModule(ctx), "com.mongodb", "org.springframework.data.mongodb"),
            ModuleCatalog.entry("db/mybatis", "com.jitlogic.zorka.instrument.db.mybatis.MybatisModule", ctx -> new MybatisModule(ctx), "org.apache.ibatis"),
            ModuleCatalog.entry("db/neo4j", "com.jitlogic.zorka.instrument.db.neo4j.Neo4jModule", ctx -> new Neo4jModule(ctx), "org.neo4j.driver", "org.springframework.data.neo4j"),
            ModuleCatalog.entry("db/r2dbc", "com.jitlogic.zorka.instrument.db.r2dbc.R2dbcModule", ctx -> new R2dbcModule(ctx), "io.r2dbc.", "io.asyncer.r2dbc.", "org.mariadb.r2dbc.", "oracle.r2dbc.", "org.springframework.r2dbc."),
            ModuleCatalog.entry("db/redis", "com.jitlogic.zorka.instrument.db.redis.RedisModule", ctx -> new RedisModule(ctx), "io.lettuce.core.", "redis.clients.jedis.", "org.springframework.data.redis."),
            ModuleCatalog.entry("db/springdata", "com.jitlogic.zorka.instrument.db.springdata.SpringDataModule", ctx -> new SpringDataModule(ctx), "org.springframework.data.repository", "org.springframework.data.jdbc.core", "org.springframework.data.rest.webmvc"),
            ModuleCatalog.entry("db/springjdbc", "com.jitlogic.zorka.instrument.db.springjdbc.SpringJdbcModule", ctx -> new SpringJdbcModule(ctx), "org.springframework.jdbc"),
            ModuleCatalog.entry("db/springtx", "com.jitlogic.zorka.instrument.db.springtx.SpringTxModule", ctx -> new SpringTxModule(ctx), "org.springframework.transaction", "org.springframework.jdbc.datasource", "org.springframework.orm", "org.springframework.jms.connection", "org.springframework.kafka.transaction", "org.springframework.amqp.rabbit.transaction"),
            ModuleCatalog.entry("ejb", "com.jitlogic.zorka.instrument.ejb.EjbModule", ctx -> new EjbModule(ctx)),
            ModuleCatalog.entry("http", "com.jitlogic.zorka.instrument.http.HttpModule", ctx -> new HttpModule(ctx), "javax.servlet", "jakarta.servlet"),
            ModuleCatalog.entry("http/jdk-client", "com.jitlogic.zorka.instrument.http.JdkClientModule", ctx -> new JdkClientModule(ctx), "sun.net.www.protocol.http.HttpURLConnection", "jdk.internal.net.http.HttpClientImpl", "sun.net.www.protocol.https.AbstractDelegateHttpsURLConnection"),
            ModuleCatalog.entry("http/jetty-client", "com.jitlogic.zorka.instrument.http.JettyClientModule", ctx -> new JettyClientModule(ctx), "org.eclipse.jetty.client."),
            ModuleCatalog.entry("http/okhttp", "com.jitlogic.zorka.instrument.http.OkHttpModule", ctx -> new OkHttpModule(ctx), "okhttp3."),
            ModuleCatalog.entry("http/spring-client", "com.jitlogic.zorka.instrument.http.SpringClientModule", ctx -> new SpringClientModule(ctx), "org.springframework.http.client."),
            ModuleCatalog.entry("http/spring-codec", "com.jitlogic.zorka.instrument.http.SpringCodecModule", ctx -> new SpringCodecModule(ctx), "org.springframework.web.servlet.mvc.method.annotation", "org.springframework.http.codec", "org.springframework.core.codec"),
            ModuleCatalog.entry("http/spring-mvc", "com.jitlogic.zorka.instrument.http.SpringMvcModule", ctx -> new SpringMvcModule(ctx), "org.springframework.web.servlet"),
            ModuleCatalog.entry("init", "com.jitlogic.zorka.instrument.agent.InitModule", ctx -> new InitModule(ctx)),
            ModuleCatalog.entry("jdbc", "com.jitlogic.zorka.instrument.db.jdbc.JdbcModule", ctx -> new JdbcModule(ctx), "java.sql.", "javax.sql.", "com.ibm.db2", "org.h2", "net.sourceforge.jtds", "com.microsoft.sqlserver.jdbc", "com.mysql.jdbc", "oracle.jdbc", "org.postgresql", "com.ibm.ws.rsadapter.jdbc", "com.mysql.cj", "org.mariadb.jdbc", "org.firebirdsql", "org.sqlite", "org.hsqldb", "org.apache.derby", "com.zaxxer.hikari", "org.apache.commons.dbcp2", "org.apache.tomcat.jdbc.pool", "oracle.ucp", "org.vibur.dbcp"),
            ModuleCatalog.entry("jms", "com.jitlogic.zorka.instrument.jms.JmsModule", ctx -> new JmsModule(ctx), "javax.jms", "jakarta.jms"),
            ModuleCatalog.entry("jvm", "com.jitlogic.zorka.instrument.agent.JvmModule", ctx -> new JvmModule(ctx)),
            ModuleCatalog.entry("lang/clojure", "com.jitlogic.zorka.instrument.lang.ClojureModule", ctx -> new ClojureModule(ctx), "clojure"),
            ModuleCatalog.entry("lang/groovy", "com.jitlogic.zorka.instrument.lang.GroovyModule", ctx -> new GroovyModule(ctx), "groovy", "org.codehaus.groovy"),
            ModuleCatalog.entry("ldap", "com.jitlogic.zorka.instrument.ldap.LdapModule", ctx -> new LdapModule(ctx), "javax.naming.directory.InitialDirContext", "javax.naming.spi.NamingManager"),
            ModuleCatalog.entry("ldap/spring", "com.jitlogic.zorka.instrument.ldap.SpringLdapModule", ctx -> new SpringLdapModule(ctx), "org.springframework.ldap"),
            ModuleCatalog.entry("libs/graphql", "com.jitlogic.zorka.instrument.libs.GraphQlModule", ctx -> new GraphQlModule(ctx), "org.springframework.graphql"),
            ModuleCatalog.entry("libs/grpc", "com.jitlogic.zorka.instrument.libs.GrpcModule", ctx -> new GrpcModule(ctx), "io.grpc"),
            ModuleCatalog.entry("libs/hystrix", "com.jitlogic.zorka.instrument.libs.HystrixModule", ctx -> new HystrixModule(ctx), "com.netflix.hystrix"),
            ModuleCatalog.entry("libs/jersey", "com.jitlogic.zorka.instrument.libs.JerseyModule", ctx -> new JerseyModule(ctx), "org.glassfish.jersey"),
            ModuleCatalog.entry("libs/quartz", "com.jitlogic.zorka.instrument.libs.QuartzModule", ctx -> new QuartzModule(ctx), "org.quartz"),
            ModuleCatalog.entry("libs/resilience4j", "com.jitlogic.zorka.instrument.libs.resilience4j.Resilience4jModule", ctx -> new Resilience4jModule(ctx), "io.github.resilience4j"),
            ModuleCatalog.entry("libs/rsocket", "com.jitlogic.zorka.instrument.libs.RSocketModule", ctx -> new RSocketModule(ctx), "io.rsocket", "org.springframework.messaging.rsocket"),
            ModuleCatalog.entry("libs/spring", "com.jitlogic.zorka.instrument.libs.SpringModule", ctx -> new SpringModule(ctx), "org.springframework"),
            ModuleCatalog.entry("libs/spring5", "com.jitlogic.zorka.instrument.libs.Spring5Module", ctx -> new Spring5Module(ctx)),
            ModuleCatalog.entry("libs/springai", "com.jitlogic.zorka.instrument.libs.SpringAiModule", ctx -> new SpringAiModule(ctx), "org.springframework.ai"),
            ModuleCatalog.entry("libs/springws", "com.jitlogic.zorka.instrument.libs.SpringWsModule", ctx -> new SpringWsModule(ctx), "org.springframework.ws"),
            ModuleCatalog.entry("libs/sslbundle", "com.jitlogic.zorka.instrument.libs.SslBundleModule", ctx -> new SslBundleModule(ctx), "org.springframework.boot.ssl."),
            ModuleCatalog.entry("libs/unboundid", "com.jitlogic.zorka.instrument.libs.UnboundidModule", ctx -> new UnboundidModule(ctx), "com.unboundid.ldap"),
            ModuleCatalog.entry("libs/webclient", "com.jitlogic.zorka.instrument.libs.WebClientModule", ctx -> new WebClientModule(ctx), "org.springframework.web.reactive.function.client", "reactor.netty.http.client", "reactor.netty.resources"),
            ModuleCatalog.entry("libs/webflux", "com.jitlogic.zorka.instrument.libs.WebFluxModule", ctx -> new WebFluxModule(ctx), "org.springframework.web.server", "org.springframework.web.reactive", "reactor.netty.http.server", "reactor.core.scheduler"),
            ModuleCatalog.entry("libs/websocket", "com.jitlogic.zorka.instrument.libs.WebSocketModule", ctx -> new WebSocketModule(ctx), "org.springframework.web.socket", "org.springframework.web.reactive.socket", "org.springframework.messaging.simp", "reactor.netty.http.server"),
            ModuleCatalog.entry("logging", "com.jitlogic.zorka.instrument.logging.LoggingModule", ctx -> new LoggingModule(ctx), "ch.qos.logback.classic.", "org.apache.logging.log4j.core."),
            ModuleCatalog.entry("mail", "com.jitlogic.zorka.instrument.mail.MailModule", ctx -> new MailModule(ctx), "jakarta.mail", "javax.mail", "org.springframework.mail"),
            ModuleCatalog.entry("messaging/amqp", "com.jitlogic.zorka.instrument.messaging.amqp.AmqpModule", ctx -> new AmqpModule(ctx), "org.apache.qpid.protonj2", "org.springframework.amqp.client"),
            ModuleCatalog.entry("messaging/kafka", "com.jitlogic.zorka.instrument.messaging.kafka.KafkaModule", ctx -> new KafkaModule(ctx), "org.apache.kafka", "org.springframework.kafka", "reactor.kafka"),
            ModuleCatalog.entry("messaging/pulsar", "com.jitlogic.zorka.instrument.messaging.pulsar.PulsarModule", ctx -> new PulsarModule(ctx), "org.apache.pulsar", "org.springframework.pulsar", "org.apache.pulsar.spring"),
            ModuleCatalog.entry("messaging/rabbit", "com.jitlogic.zorka.instrument.messaging.rabbit.RabbitModule", ctx -> new RabbitModule(ctx), "com.rabbitmq", "org.springframework.amqp.rabbit", "org.springframework.amqp.rabbitmq", "org.springframework.rabbit.stream"),
            ModuleCatalog.entry("metrics", "com.jitlogic.zorka.instrument.agent.MetricsModule", ctx -> new MetricsModule(ctx)),
            ModuleCatalog.entry("rest", "com.jitlogic.zorka.instrument.rest.RestModule", ctx -> new RestModule(ctx)),
            ModuleCatalog.entry("security", "com.jitlogic.zorka.instrument.security.SecurityModule", ctx -> new SecurityModule(ctx), "org.springframework.security", "org.apereo.cas.client"),
            ModuleCatalog.entry("servers/glassfish", "com.jitlogic.zorka.instrument.servers.GlassfishModule", ctx -> new GlassfishModule(ctx), "com.sun.enterprise"),
            ModuleCatalog.entry("servers/grizzly", "com.jitlogic.zorka.instrument.servers.GrizzlyModule", ctx -> new GrizzlyModule(ctx), "org.glassfish.grizzly"),
            ModuleCatalog.entry("servers/jbossejb", "com.jitlogic.zorka.instrument.servers.JbossEjbModule", ctx -> new JbossEjbModule(ctx)),
            ModuleCatalog.entry("servers/jetty", "com.jitlogic.zorka.instrument.servers.JettyModule", ctx -> new JettyModule(ctx), "org.eclipse.jetty"),
            ModuleCatalog.entry("servers/undertow", "com.jitlogic.zorka.instrument.servers.UndertowModule", ctx -> new UndertowModule(ctx), "io.undertow"),
            ModuleCatalog.entry("servers/wls", "com.jitlogic.zorka.instrument.servers.WlsModule", ctx -> new WlsModule(ctx), "com.bea", "weblogic"),
            ModuleCatalog.entry("soap", "com.jitlogic.zorka.instrument.soap.SoapModule", ctx -> new SoapModule(ctx)),
            ModuleCatalog.entry("spring/async", "com.jitlogic.zorka.instrument.spring.async.AsyncModule", ctx -> new AsyncModule(ctx), "org.springframework.aop.interceptor", "org.springframework.scheduling.concurrent", "org.springframework.core.task"),
            ModuleCatalog.entry("spring/batch", "com.jitlogic.zorka.instrument.spring.batch.BatchModule", ctx -> new BatchModule(ctx), "org.springframework.batch"),
            ModuleCatalog.entry("spring/cloud", "com.jitlogic.zorka.instrument.spring.cloud.CloudModule", ctx -> new CloudModule(ctx), "feign", "org.springframework.cloud.openfeign", "org.springframework.cloud.stream", "org.springframework.cloud.gateway"),
            ModuleCatalog.entry("spring/integration", "com.jitlogic.zorka.instrument.spring.integration.IntegrationModule", ctx -> new IntegrationModule(ctx), "org.springframework.integration"),
            ModuleCatalog.entry("spring/lifecycle", "com.jitlogic.zorka.instrument.spring.lifecycle.SpringLifecycleModule", ctx -> new SpringLifecycleModule(ctx), "org.springframework.boot"),
            ModuleCatalog.entry("spring/resilience", "com.jitlogic.zorka.instrument.spring.resilience.SpringResilienceModule", ctx -> new SpringResilienceModule(ctx), "org.springframework.retry", "org.springframework.core.retry", "org.springframework.resilience"),
            ModuleCatalog.entry("spring/scheduling", "com.jitlogic.zorka.instrument.spring.scheduling.SchedulingModule", ctx -> new SchedulingModule(ctx), "org.springframework.scheduling"),
            ModuleCatalog.entry("spring/startup", "com.jitlogic.zorka.instrument.spring.startup.SpringStartupModule", ctx -> new SpringStartupModule(ctx), "org.springframework.boot"),
            ModuleCatalog.entry("spring/task", "com.jitlogic.zorka.instrument.spring.task.TaskModule", ctx -> new TaskModule(ctx), "org.springframework.cloud.task"),
            ModuleCatalog.entry("tracer", "com.jitlogic.zorka.instrument.agent.TracerModule", ctx -> new TracerModule(ctx)),
            ModuleCatalog.entry("zabbix", "com.jitlogic.zorka.instrument.agent.ZabbixModule", ctx -> new ZabbixModule(ctx))
        )
            .withAlias("sql", "jdbc")
            .withAlias("jdbc/db2", "jdbc")
            .withAlias("jdbc/h2", "jdbc")
            .withAlias("jdbc/jtds", "jdbc")
            .withAlias("jdbc/mssql", "jdbc")
            .withAlias("jdbc/mysql", "jdbc")
            .withAlias("jdbc/oracle", "jdbc")
            .withAlias("jdbc/pgsql", "jdbc")
            .withAlias("jdbc/wasjdbc", "jdbc");
    }
}
