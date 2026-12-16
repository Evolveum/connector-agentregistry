# agentregistry Connector

Low-code connector for [agentregistry](https://github.com/agentregistry-dev/agentregistry), built on the SCIMREST
framework. agentregistry is a catalog of approved agents, MCP servers, prompts and skills. It also lists what runs in a
runtime such as kagent. The connector reads both from the agentregistry REST API. It can also add agents, prompts and
skills to the catalog and remove them. Adding an agent is how midPoint approves it, and removing it takes the approval
back.

## Object classes

| Object class | Source in the API | One object is | `__UID__` and `__NAME__` |
|---|---|---|---|
| `Agent` | `/v0/agents` | latest tag of an approved agent | agent name |
| `McpServer` | `/v0/mcpservers` | latest tag of an approved MCP server | server name |
| `Prompt` | `/v0/prompts` | latest tag of a prompt, the instructions of an agent | prompt name |
| `Skill` | `/v0/skills` | latest tag of a skill, a folder in a Git repository | skill name |
| `Deployment` | `/v0/deployments` | an agent or MCP server that runs in a runtime | deployment name |

| Object class | Attributes |
|---|---|
| `Agent` | `tag`, `title`, `description`, `instructions`, `mcpServers` (multivalued), `skills` (multivalued), `created`, `updated` |
| `McpServer` | `tag`, `title`, `description`, `transport`, `url`, `created`, `updated` |
| `Prompt` | `tag`, `description`, `content`, `created`, `updated` |
| `Skill` | `tag`, `title`, `description`, `repositoryUrl`, `repositoryBranch`, `repositoryCommit`, `repositorySubfolder`, `ready`, `created`, `updated` |
| `Deployment` | `targetKind`, `targetName`, `targetTag`, `runtime`, `desiredState`, `origin`, `ready`, `created`, `updated` |

The registry creates a `Deployment` with `origin` = `discovered` for everything it finds in kagent, also for agents that
are not in the catalog. A difference between `Agent` and the `Deployment` objects with `targetKind` = `Agent` shows
agents that run without approval. Discovered deployments have `targetTag` = `unknown`, because the registry does not
pair them with a catalog entry.

`Deployment` supports an equality filter on `targetKind`, so a midPoint object type can take only the deployed agents
(`attributes/ri:targetKind = "Agent"`). The API has no such filter, so the connector reads all deployments and keeps
the matching ones.

An agent points to other catalog entries by name: `instructions` to a `Prompt`, `mcpServers` to `McpServer` entries
and `skills` to `Skill` entries. `mcpServers` and `skills` are not part of the API response. The API returns lists of
references `{kind, name}`, and the basic JSON path of the schema cannot collect values from a list of objects. The
search scripts copy the names into extra fields.

The registry reads the Git repository of a skill and reports the result in the `Ready` condition, which is the
attribute `ready`. A skill without a repository has `ready` = `False` with the reason `SourceMissing`. A repository that
cannot be read gives `False` with the reason `SourceUnresolvable`. The reference to Git credentials
(`spec.source.repository.credentialsRef`) is not read.

## Write operations

| Object class | Create | Delete | Update |
|---|---|---|---|
| `Agent` | `POST /v0/apply` | `DELETE /v0/agents/{name}/latest` | no |
| `Prompt` | `POST /v0/apply` | `DELETE /v0/prompts/{name}/latest` | no |
| `Skill` | `POST /v0/apply` | `DELETE /v0/skills/{name}/latest` | no |
| `McpServer`, `Deployment` | no | no | no |

| Object class | Create takes `__NAME__` and optionally |
|---|---|
| `Agent` | `title`, `description`, `instructions` (name of a `Prompt` entry), `mcpServers` (names of `McpServer` entries), `skills` (names of `Skill` entries) |
| `Prompt` | `description`, `content` |
| `Skill` | `title`, `description`, `repositoryUrl`, `repositoryBranch`, `repositoryCommit`, `repositorySubfolder` |

Every entry that an agent references must exist in the catalog, otherwise the registry rejects the agent. A prompt or
a skill is therefore created before the agent that uses it. Other attributes are read-only, and a create that sets
them fails. No attribute is updatable.

Create is written in Java (`CatalogCreate`), delete in YAML. The YAML create endpoint of SCIMREST builds the
request body only from the attributes and does not accept a custom body. The registry needs the constant
`apiVersion` and `kind` and the references as objects. Two more details of the API are handled in Java:

| Behaviour of `/v0/apply` | Handling in the connector |
|---|---|
| It is an upsert. An entry with the same name is overwritten (`status` = `configured`). | The connector reads the entry first and ends with `AlreadyExistsException` when it exists. |
| A rejected entry also returns HTTP 200, with `status` = `failed` and `error`. | The connector checks `status` and ends with `InvalidAttributeValueException` and the error of the registry. |

Delete removes the entry from the catalog. The registry marks it as deleted, and it is no longer listed, even with
`includeTerminating=true`. The same name can be created again. A running agent is not affected.

The registry does not check references on delete. A prompt or a skill that an agent uses can be deleted, and the
agent then keeps a name that points to nothing. midPoint has to remove the reference or keep the entry.

## Configuration

| Property | Value |
|---|---|
| `baseAddress` | Base address of the agentregistry API without `/v0`, for example `http://localhost:12121` |
| `restTokenValue` | Empty. The API of the local test environment has no authentication. |

All other settings are hidden in `configurationOverride.properties`. ConnId uses that file only to hide properties
marked `ignore`. Other values in it are not applied, so the test endpoint is set in `AgentregistryConfiguration`.
The test operation reads `/v0/health`.

## Building

Requirements: Java 21, Maven 3.9 and access to `nexus.evolveum.com`, or the SCIMREST framework installed in the local
Maven repository.

```sh
mvn clean package
```

The bundle for midPoint is `target/connector-agentregistry-<version>.jar`.

## Testing

```sh
mvn test
```

| Test | Checks |
|---|---|
| `SchemaSmokeTest` | The five object classes and their attributes are in the schema. |
| `MockSmokeTest` | Search and lookup by UID for all object classes against WireMock, the prompt and skills of an agent, the `targetKind` filter, `404` as no result, the test operation, no credentials sent. |
| `WriteMockTest` | Create and delete of `Agent`, `Prompt` and `Skill` against WireMock: request body, existing entry, rejected entry, invalid name, read-only attributes and attributes of another class, unknown entry, read-only classes. |
| `LiveSmokeIT` | Reads against a running registry, and create, read and delete of a test prompt, skill and agent, in the `live-tests` profile. |

The WireMock responses in `src/test/resources/fixtures/` were recorded from the local test environment
(repository `agent-management`). They contain no secrets. The skill and the agent that uses it were recorded with a
temporary entry `connector-write-check`, which was deleted afterwards.

### Live tests

The live tests need `AGENTREGISTRY_BASE_URL` and skip themselves when it is not set.
`catalogEntriesAreCreatedAndDeleted` writes to the catalog. It creates a prompt, a skill and an agent that uses both,
all named `connector-live-test`, and deletes them at the end, also when it fails. The skill has no repository, so the
registry does not contact any Git server. The tests need only the MCP servers of the installation guide and do not
depend on any agent in the catalog.

```sh
kubectl -n agentregistry port-forward svc/agentregistry 12121:12121
AGENTREGISTRY_BASE_URL=http://localhost:12121 mvn -P live-tests verify
```

## Limitations

| Limitation | Reason |
|---|---|
| `McpServer` is read-only | The task needs only the discovery of MCP servers. `McpServer` uses the same `/v0/apply` call and can be added to `CatalogCreate` the same way. |
| No update, no rename | The connector has no update operation. `__NAME__` is derived from `__UID__` by the framework and stays marked as updatable in the schema, but a rename fails. |
| Short race on create | Between the check and the apply, another client can create the same entry. The apply then changes it, and the connector reports `AlreadyExistsException`. |
| No Git credentials for skills | `credentialsRef` of a skill repository is neither read nor written. A skill created by the connector has no credentials, so the registry can read only a repository that needs none. |
| No authentication | The registry API of the local test environment has none, so anyone who reaches the API can write. |
| Default namespace of the registry only | The local test environment uses only the default namespace. |
| At most 500 objects of each class | All lists are read in one page with `limit=500`. Paging by `nextCursor` is not implemented. |
| Latest tag only | Older tags of a catalog entry are not read. |
| No `Model` object class | In agentregistry 0.5.0 a `Model` entry accepts only the provider `bedrock`. The models of the local test environment (OpenAI compatible and Ollama) cannot be added, so there is nothing to read and test. |
| Remote MCP servers only | `transport` and `url` come from `spec.remote`. Servers started from a package have no such fields. |

## Connector layout

```
src/main/java/.../agentregistry/
  AgentregistryConnector.java      adds the Java create to the Agent, Prompt and Skill handlers
  CatalogCreate.java               create of a catalog agent, prompt or skill through /v0/apply
  CreateAttributes.java            reads the attributes of a create request
  CreatingHandler.java             object class handler with an extra create operation
  Requests.java                    HTTP calls and error mapping of the Java operations
src/main/resources/
  connector.manifest.yaml          registers the schema, search and delete files
  configurationOverride.properties hides unused settings and the test endpoint
  Messages.properties              labels and help texts of the configuration
  objects/Agent/
    schema.yaml                    attributes and identifier bindings
    search.all.yaml                lists the latest tag of each agent, adds mcpServerNames and skillNames
    search.id.yaml                 reads one agent by name, adds mcpServerNames and skillNames
    delete.yaml                    deletes the latest tag of an agent
  objects/Prompt/, objects/Skill/
    schema.yaml                    attributes mapped with JSONPath
    search.all.yaml                lists the latest tag of each entry
    search.id.yaml                 reads one entry by name
    delete.yaml                    deletes the latest tag of an entry
  objects/McpServer/
    schema.yaml                    attributes mapped with JSONPath
    search.all.yaml                lists the latest tag of each MCP server
    search.id.yaml                 reads one MCP server by name
  objects/Deployment/
    schema.yaml                    attributes mapped with JSONPath
    search.all.yaml                lists the deployments
    search.id.yaml                 reads one deployment by name
    search.custom.groovy           search by targetKind
```
