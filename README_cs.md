# Janus backend

Backendový a infrastrukturní základ pro lokální vývoj a dev deployment. Prvním
modulárními DDD řezy jsou lokální registrace a autentizace uživatele, vytváření
a úprava vlastních agentů a vlastní chaty s historií uživatelských zpráv.
Zprávy `SINGLE` a `PARALLEL` nyní vytvářejí samostatně uložené Agent Runs,
odesílají je přes transakční outbox a lokální Service Bus emulator, spouštějí
je přes hostitelský Codex app-server a jejich stav streamují přes SSE. Syntéza
zatím úmyslně chybí.

## Technologický základ

- Eclipse Temurin / OpenJDK 25 LTS
- Kotlin 2.4.0
- Quarkus 3.38.3
- Gradle 9.5.0 s Kotlin DSL a Wrapperem
- Detekt 2.0.0-alpha.6, ktlint Gradle plugin 14.2.0 a ktlint 1.8.0
- PostgreSQL 18.6 a Flyway
- MongoDB 8.3.2
- Redis 8.8.2 pro distribuované API limity a SSE connection leases
- SmallRye OpenAPI a Swagger UI
- Quarkus Security s Jakarta Persistence identity providerem
- OpenTelemetry Collector 0.159.0
- SmallRye Health
- Jupiter testovací API, Quarkus test support a Testcontainers 2.0.5
- Docker Compose, k3s 1.36.3 a self-contained Helm chart

Quarkus 3.31 a novější používá pod Jupiter API JUnit 6 a aktuální artifact
`quarkus-junit`. Doslovné připnutí na JUnit 5 by vyžadovalo již nepodporovanou
řadu Quarkus 3.30, proto setup používá aktuální podporovanou kombinaci.

## Lokální vývoj v Dockeru

Volitelně zkopírujte a upravte výchozí development proměnné:

```sh
cp .env.example .env
```

Spusťte celý stack s Quarkus live reloadem:

```sh
docker compose up --build
```

Spouštění agentů používá také lokální Azure Service Bus Emulator a Codex
app-server běžící na hostu. Před prvním kompletním startem je potřeba v `.env`
výslovně přijmout vývojové licence emulátoru a SQL Serveru, vytvořit lokální
Codex capability token a na hostu spustit autentizovaný WebSocket listener.
Přesný postup, bezpečnostní hranice a health check popisuje
[`infra/servicebus/README.md`](infra/servicebus/README.md). Emulator je pouze
lokální dev/test transport; zdrojem pravdy zůstává PostgreSQL. Compose zapíná
per-run MCP allow-list pomocí `JANUS_CODEX_MCP_ENABLED=true`; hostitelský proces
přesto startuje se všemi známými MCP servery a Codex Apps vypnutými, dokud je
konkrétní run explicitně nevybere.

Všechny projektové Docker images, kontejnery, služby, volumes a síť používají
prefix `janus-`. Výchozí endpointy:

- aplikace: <http://localhost:8080>
- registrace: `POST http://localhost:8080/api/v1/auth/registrations`
- přihlášení: `POST http://localhost:8080/api/v1/auth/sessions`
- přihlášený uživatel: `GET http://localhost:8080/api/v1/auth/me`
- seznam agentů: `GET http://localhost:8080/api/v1/agents`
- vytvoření agenta: `POST http://localhost:8080/api/v1/agents`
- úprava agenta: `PUT http://localhost:8080/api/v1/agents/{uuid}`
- seznam/vytvoření chatů: `GET|POST http://localhost:8080/api/v1/chats`
- detail/přejmenování/smazání: `GET|PUT|DELETE http://localhost:8080/api/v1/chats/{uuid}`
- přidání uživatelské zprávy: `POST http://localhost:8080/api/v1/chats/{uuid}/messages`
- health: <http://localhost:8080/q/health>
- OpenAPI: <http://localhost:8080/q/openapi>
- Swagger UI: <http://localhost:8080/q/swagger-ui>
- OpenTelemetry OTLP/gRPC: `localhost:4317`
- OpenTelemetry OTLP/HTTP: `localhost:4318`
- lokální Service Bus AMQP: `127.0.0.1:5672`
- health lokálního Service Bus: <http://127.0.0.1:5300/health>
- Redis: `127.0.0.1:6379` (s heslem, pouze pro lokální vývoj)

Stack zastavíte příkazem:

```sh
docker compose down
```

Named volumes zůstávají zachované. `docker compose down --volumes` použijte
jen tehdy, když chcete nenávratně odstranit lokální databázová data.

Backendový `Makefile` spouští existující Gradle příkazy ve vývojovém Docker
image, takže host potřebuje pouze Make a Docker:

```sh
make help
make up-build
make lint
make test
make build
make down
```

`make integration-test` připojí hostitelský Docker socket pouze do
jednorázového testovacího runneru, aby Testcontainers mohl spouštět PostgreSQL,
MongoDB a Redis kontejnery. Běžná vývojová služba přístup k Docker socketu nemá.

## Lokální vývoj přes Gradle

Je potřeba plný JDK 25 (ne pouze JRE). Databáze a collector lze spustit
samostatně:

```sh
docker compose up -d janus-postgresql janus-mongodb janus-redis janus-otel-collector
./gradlew --no-configuration-cache --console=plain quarkusDev
```

Základní ověření bez povinného Dockeru:

```sh
./gradlew detekt ktlintCheck
./gradlew test
./gradlew quarkusBuild
```

Automatické opravy formátování aplikujete pomocí:

```sh
./gradlew ktlintFormat
```

Integrační testy jsou uložené u příslušných modulů pod
`src/test/kotlin/com/takeres/janus/**/integration` a vybírá je JUnit tag
`integration`. Samostatný task spustí PostgreSQL, MongoDB a Redis přes Testcontainers;
kontejnerový smoke test se při nedostupném Dockeru korektně přeskočí:

```sh
./gradlew integrationTest
```

## JVM image

Produkční JVM image používá multi-stage Docker build. Builder spustí repository
Gradle Wrapper na JDK 25 a runtime stage obsahuje pouze výslednou Quarkus
aplikaci. Server s Dockerem nepotřebuje lokální Javu, Gradle ani předem
vytvořený adresář `build/`:

```sh
docker build --file src/main/docker/Dockerfile.jvm --tag janus-backend:dev .
```

`src/main/docker/Dockerfile.dev` je určený pro Compose a live reload.
`src/main/docker/Dockerfile.jvm` samostatně aplikaci sestaví a vytvoří výsledný
runtime image. Lokální Gradle a IntelliJ workflow zůstává dostupný na počítači s
JDK 25.

Compose ukládá generovaný dev-mode output do volume `janus-backend-build`.
Z hostu jsou bind-mounted pouze zdrojové soubory, takže si kontejnerové a
hostitelské Gradle cache nebo build artefakty nekolidují přes oprávnění.

## k3s a Helm

Pinned lokální k3s instalaci obsahuje `infra/k3s/install.sh`. Skript používá
oficiální privilegovaný instalátor k3s; před spuštěním jej zkontrolujte:

```sh
sudo ./infra/k3s/install.sh
./infra/k3s/deploy.sh
```

Deploy skript sestaví aplikaci a JVM image, importuje image do containerd k3s
a provede `helm upgrade --install` do namespace `janus-dev`.

Chart lze použít i ručně:

```sh
helm lint helm/janus-backend
helm upgrade --install janus-backend helm/janus-backend \
  --namespace janus-dev \
  --create-namespace \
  --wait
```

Chart je self-contained a pro dev cluster nasazuje backend, PostgreSQL,
MongoDB, Redis i OpenTelemetry Collector. Výchozí hesla jsou pouze pro izolovaný
lokální development; pro jakékoli sdílené prostředí je vždy přepište.

## Identity API

Registrace přijímá JSON s `email` a `password`. Přihlášení používá Quarkus form
authentication kontrakt (`application/x-www-form-urlencoded`) a uloží identitu
do šifrovaného HttpOnly cookie. Vue frontend po registraci automaticky provede
přihlášení, takže nový uživatel rovnou vstoupí do aplikace. Ve stejné transakci
s registrací vzniknou také vlastní výchozí agenti `Košík` s connectorem `KOSIK`
a `Rohlík` s connectorem `ROHLIK`.

Šifrovací klíč session cookie se nastavuje přes
`JANUS_AUTH_SESSION_ENCRYPTION_KEY`. Hodnota uložená v repozitáři je pouze pro
izolovaný lokální vývoj a v každém sdíleném prostředí musí být nahrazena.

## API limity a audit

Redisové sliding windows povolí z jedné klientské IP jednu registraci za 30
sekund, jeden pokus o přihlášení za 20 sekund a nejvýše pět chybných hesel za
minutu pro jednu normalizovanou přihlašovací identitu. Přihlášený uživatel smí
za minutu vytvořit nejvýše 20 agentů, konkrétního agenta upravit nejvýše 30krát
a odeslat nejvýše 30 chatových zpráv. Jeden uživatel může držet nejvýše tři
souběžná SSE spojení; dvouminutové leases se obnovují, při odpojení uvolní a po
pádu procesu samy expirují.

Odmítnutý požadavek vrací `429 Too Many Requests`, hlavičku `Retry-After` a kód
`rate_limit_exceeded`. Pokud Redis nedokáže rozhodnout, chráněné operace se
fail-closed odmítnou pomocí `503 rate_limit_unavailable`. Redis vidí pouze
HMAC-pseudonymizované subjekty. Rozhodnutí a lifecycle SSE leases se best-effort
ukládají do MongoDB kolekce `rate_limit_audit_events`, která má 30denní TTL
index a neobsahuje surové IP adresy, e-maily, hesla, cookies ani request body.
Mimo izolovaný lokální vývoj přepište `JANUS_REDIS_PASSWORD` i
`JANUS_RATE_LIMIT_AUDIT_HASH_KEY`. Za reverse proxy nastavte Quarkusu důvěru ve
forwarded client adresy pouze pro konkrétní proxy; jinak klienti záměrně sdílejí
IP bucket proxy serveru.

## Agents API

Přihlášený uživatel může vypsat, vytvořit a upravit pouze vlastní agenty. JSON
kontrakt obsahuje `uuid`, `name`, `instructions` a `connectorCodes`; podporované
kódy jsou zatím `KOSIK` a `ROHLIK`, včetně obou současně na jednom agentovi.
Vlastní `instructions` jsou volitelné a při vypnutí používají prázdný řetězec.
Veřejné UUID je oddělené od interního numerického databázového klíče. Vytvoření
i úprava agenta a jeho řádků v `agent_connector` probíhá v jedné transakci.
Connector kód je pouze konfigurační metadata a nenahrazuje budoucí ověření
uživatelem vlastněné Connection ani oprávnění konkrétního tool callu.

## Chats API

Přihlášený uživatel může vytvářet, vypisovat, zobrazovat, přejmenovat a mazat
pouze vlastní chaty a přidávat do nich uživatelské zprávy. Každá zpráva ukládá
text, čas vytvoření, execution mode (`SINGLE`, `PARALLEL` nebo `SYNTHESIZE`) a
relační uspořádaný výběr vlastních Agent IDs. Veřejný kontrakt obsahuje pouze
UUID; PostgreSQL vazby používají interní numerické klíče. `SINGLE` a `PARALLEL`
vytvoří pro každého recipienta samostatně sledovaný Agent Run a transakční
outbox řádek. Consumer lokálního Service Busu spustí run přes hostitelský Codex
app-server a SSE streamuje persistované snapshoty vlastníkovi chatu. První run
dvojice `(Chat, Agent)` založí trvalý Codex thread a další runy stejné dvojice
jej obnoví. Service Bus sessions je provedou ve správném pořadí, zatímco jiné
Chaty a Agents mohou běžet souběžně. `SYNTHESIZE` je explicitně odmítnutý,
dokud nevznikne samostatný Synthesis Run; každý run překládá své uložené
connector kódy `KOSIK`/`ROHLIK` na fail-closed Codex MCP allow-list. Vybrané
servery jsou povolené a povinné, nevybrané servery i všechny Codex Apps
zůstávají vypnuté. Nejde ještě o plný model uživatelských Connections ani
persistovaný audit Tool Calls.

## Databázové migrace

Flyway je zapojený a migration location je `src/main/resources/db/migration`.
`V1__create_user_accounts.sql` vlastní první PostgreSQL schéma identity modulu a
`V2__create_agents.sql` přidává vlastněné agenty a vazbu `agent_connector` a
`V4__create_chats_and_user_messages.sql` přidává vlastní chaty, zprávy a jejich
relační výběr agentů. `V5__allow_blank_agent_instructions.sql` mění vlastní
instrukce agenta na volitelné. `V6__create_agent_runs_and_outbox.sql` přidává
lifecycle/provenance Agent Runs a transakční dispatch outbox a
`V7__require_agent_run_provider_ids_together.sql` vynucuje společné uložení
provider thread/turn identifikátorů bez změny již aplikované `V6`.
`V8__snapshot_agent_run_connectors.sql` zachovává connector policy konkrétního
runu a `V9__mark_resumable_agent_run_threads.sql` odlišuje nové trvalé Codex
thready od starších dočasných. Aplikované migrace jsou neměnné; každá další
změna schématu musí vzniknout jako nová verzovaná migrace.
