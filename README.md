> **Based on [Snail AI](https://github.com/aizuda/snail-ai) by opensnail / aizuda (Apache License 2.0).**
> This repository is a renamed copy of Snail AI (state of May 2026) with translated comments and the changes listed in [NOTICE](NOTICE). The platform itself was designed and written by the Snail AI authors.

## 🧠 What is Anik AI?

**Anik AI** is a self-hosted, out-of-the-box enterprise AI agent platform. Connect multiple large language models (LLMs), build and orchestrate intelligent agents, manage knowledge bases with RAG (Retrieval-Augmented Generation), and expose everything through a clean admin UI and standardized OpenAPI — all from a single deployable JAR.

> Think of it as your **self-hosted AI backend** — wire up your models, create agents with persistent memory and reusable skills, and integrate via a clean REST API.

---

## ✨ Core Features

| Feature | Description |
|---|---|
| 🤖 **Multi-model Management** | Connect and switch between multiple LLM providers (OpenAI, etc.) from one place |
| 🧠 **Agent Orchestration** | Build composable, multi-agent workflows with tool and skill support |
| 📚 **RAG Knowledge Base** | Search in your documents. Works right away with the built-in vector store; PostgreSQL (pgvector), Milvus and Elasticsearch are possible |
| 💾 **Long-term Memory** | Agents remember conversations across sessions for contextual coherence |
| 🔧 **Skill Management** | Extend agent capabilities with configurable, reusable skill definitions |
| 📁 **Resource Management** | Upload and parse documents (PDF, Office); object storage via MinIO or local disk |
| 🌐 **OpenAPI** | Standardized REST API for seamless third-party integrations |
| 🖥️ **Admin Dashboard** | Modern management UI built on SoybeanAdmin (Vue 3) |

---

## ⚡ Quick start

### With Docker

```bash
echo "ANIK_AI_APP_TOKEN=$(openssl rand -hex 24)" > .env
docker compose up --build
docker compose exec server cat /data/initial-admin-password.txt
```

Open <http://localhost:8080/anik-ai/> and sign in as `admin` with that password. Then

1. **Models**: add a chat model (OpenAI or any service with the same API) and, for knowledge bases, an embedding model
2. **Knowledge base** (optional): choose the *Built-in vector store* and upload documents
3. **Agents**: create one, choose the app `default`, and chat

### Without Docker

Needs Java 25 and Maven 3.9.

```bash
mvn package                       # builds everything and runs the tests
ANIK_AI_BOOTSTRAP_APP_ID=default ANIK_AI_BOOTSTRAP_APP_TOKEN=<20 or more random characters> \
  java -jar anik-ai-starter/target/anik-ai-server-exec.jar
# second terminal: the agent node, which talks to the models
ANIK_AI_APP_ID=default ANIK_AI_APP_TOKEN=<the same token> \
  java -jar anik-ai-agent-example/target/anik-ai-agent-example.jar
```

The first password is in `data/initial-admin-password.txt`. The file disappears at a start after you changed the password.

---

## 🏗️ How it fits together

```
browser / your app ──HTTP──▶ server (anik-ai-starter) ◀──gRPC + app token──▶ agent node(s) ──▶ model API, MCP servers, tools
                               │ users, agents, knowledge bases, conversations
                               ▼
                             H2 file (default) or MySQL
```

| Module | Content |
|---|---|
| `anik-ai-starter` | The server: start class, configuration, database scripts, compiled admin pages |
| `anik-ai-admin`, `anik-ai-openapi` | API of the admin pages, API for other applications |
| `anik-ai-features` | Knowledge bases, memory, skills, models, files |
| `anik-ai-agent`, `anik-ai-agent-example` | Library for agent nodes, and a node ready to start |
| `anik-ai-persistence`, `anik-ai-commons` | Database and vector stores, shared code |

---

## ⚙️ Settings

All settings are environment variables; the full list is in [`application.yml`](anik-ai-starter/src/main/resources/application.yml).

| Server | Default | |
|---|---|---|
| `ANIK_AI_DATA_DIR` | `./data` | Database, files and secret. **Back it up as a whole** |
| `ANIK_AI_SECRET` | created in the data directory | Signs logins and encrypts the API keys of the models |
| `ANIK_AI_ADMIN_PASSWORD` | random | Password of `admin`, only for the very first start |
| `ANIK_AI_ALLOW_REGISTRATION` | `false` | Lets everybody make an account |
| `ANIK_AI_BOOTSTRAP_APP_ID`, `_APP_TOKEN` | – | Creates an app for the agent node |
| `ANIK_AI_DB_URL`, `_DRIVER`, `_USER`, `_PASSWORD` | H2 file | MySQL: `jdbc:mysql://host:3306/anik_ai`, `com.mysql.cj.jdbc.Driver` |
| `ANIK_AI_PORT`, `ANIK_AI_GRPC_PORT` | `8080`, `18888` | |
| `ANIK_AI_TIMEZONE` | of the computer | For example `Asia/Dhaka` |

| Agent node | Default | |
|---|---|---|
| `ANIK_AI_APP_ID`, `ANIK_AI_APP_TOKEN` | – | The app this node works for |
| `ANIK_AI_SERVER_HOST`, `ANIK_AI_SERVER_PORT` | `127.0.0.1`, `18888` | gRPC address of the server |
| `ANIK_AI_AGENT_HOST`, `ANIK_AI_AGENT_PORT` | found, `18889` | Where the server reaches this node |
| `ANIK_AI_SHELL_ENABLED` | `false` | Lets skills run commands on the node |
| `ANIK_AI_HTTP_ALLOWED_HOSTS` | – | Hosts in your own network the model may call |

Tables are created at the first start, in H2 and in an empty MySQL database. Databases of older versions get what they lack; make a backup first.

---

## 🔒 Security

- Server and nodes refuse every gRPC call without the token of an enabled app, and a node only gets the knowledge bases, skills and agents of its own app. The connection itself is **not encrypted**: keep ports 18888 and 18889 in a private network, or put TLS in front.
- `ANIK_AI_SHELL_ENABLED=true` gives the model a shell with the rights of the node. Everybody who chats with the agent can influence what it runs. Only do this in a container that holds nothing else.
- Put a reverse proxy with HTTPS in front of the server before others use it.

---

## 🔌 API for other applications

Every app has an id and a token (page *Applications*). It sees the agents that belong to it.

```bash
curl http://localhost:8080/anik-ai/openapi/v1/agents \
  -H "Anik-Ai-App-Id: default" -H "Anik-Ai-Token: $ANIK_AI_APP_TOKEN"
```

Register a user (`POST /openapi/v1/user/register`), then chat with `POST /openapi/v1/agent/chat` (stream) or `/agent/chat/sync`. The example node shows all calls in Swagger UI at <http://localhost:8081/swagger-ui.html>.

---

## 🧪 Tests

`mvn test` covers passwords, encryption, tool limits, the gRPC guard, the database setup and the built-in vector store. With `TEST_DB_URL` and `TEST_DB_PASSWORD` the database tests run on an empty MySQL database.

---

## 📄 License

[Apache License 2.0](LICENSE), like the original. Please keep the [NOTICE](NOTICE) and the author names in the source files.
