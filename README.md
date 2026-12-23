# agentregistry Connector

Low-code connector for [agentregistry](https://github.com/agentregistry-dev/agentregistry), built on the SCIMREST
framework. agentregistry is a catalog of approved agents, MCP servers, prompts and skills. It also lists what runs in a
runtime such as kagent. The connector reads both from the agentregistry REST API. It can also add agents, MCP
servers, prompts and skills to the catalog, change them and remove them. Adding an agent is how midPoint approves it,
and removing it takes the approval back.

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

agentregistry 0.5.0 discovers agents through the API of kagent 0.10. kagent 1.x answers the old addresses with an empty
body, so the registry sees no agents there and deletes its discovered deployments. The sample environment
(`agent-management`) therefore puts a small read-only bridge between them. The connector itself does not change.

`Deployment` supports an equality filter on `targetKind`, so a midPoint object type can take only the deployed agents
(`attributes/ri:targetKind = "Agent"`). The API has no such filter, so the connector reads all deployments and keeps
the matching ones.

Every object is found by `__UID__` or by `__NAME__`. midPoint searches by `__NAME__` when a create ends with
`AlreadyExistsException`, to find the entry that is in the way.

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
| `Agent` | `POST /v0/apply` | `DELETE /v0/agents/{name}/latest` | read, then `POST /v0/apply` |
| `Prompt` | `POST /v0/apply` | `DELETE /v0/prompts/{name}/latest` | read, then `POST /v0/apply` |
| `Skill` | `POST /v0/apply` | `DELETE /v0/skills/{name}/latest` | read, then `POST /v0/apply` |
| `McpServer` | `POST /v0/apply` | `DELETE /v0/mcpservers/{name}/latest` | read, then `POST /v0/apply` |
| `Deployment` | no | no | no |

| Object class | Create takes `__NAME__` and | Update changes |
|---|---|---|
| `Agent` | optionally `title`, `description`, `instructions` (name of a `Prompt` entry), `mcpServers` (names of `McpServer` entries), `skills` (names of `Skill` entries) | the same attributes |
| `Prompt` | optionally `description`, `content` | the same attributes |
| `Skill` | optionally `title`, `description`, `repositoryUrl`, `repositoryBranch`, `repositoryCommit`, `repositorySubfolder` | the same attributes |
| `McpServer` | `transport` and `url`, optionally `title`, `description` | the same attributes, `transport` and `url` cannot be removed |

Every entry that an agent references must exist in the catalog, otherwise the registry rejects the agent. A prompt,
a skill or an MCP server is therefore created before the agent that uses it. Other attributes are read-only, and a
create or update that sets them fails. The name is the UID and cannot change. The connector writes only remote MCP
servers. A server started from a package has no `transport` and `url`, and its package source is kept on update.

`Deployment` stays read-only. A deployment is the running agent or MCP server, and the registry finds it by itself.

Create and update are written in Java (`CatalogCreate`, `CatalogUpdate`), delete in YAML. Both Java operations use
the same table of attributes and their place in `spec` (`CatalogKind`). The YAML create endpoint of SCIMREST builds the
request body only from the attributes and does not accept a custom body. The registry needs the constant
`apiVersion` and `kind` and the references as objects. Two more details of the API are handled in Java:

| Behaviour of `/v0/apply` | Handling in the connector |
|---|---|
| It is an upsert. An entry with the same name is overwritten (`status` = `configured`). | The connector reads the entry first and ends with `AlreadyExistsException` when it exists. |
| A rejected entry also returns HTTP 200, with `status` = `failed` and `error`. | The connector checks `status` and ends with `InvalidAttributeValueException` and the error of the registry. |
| A validation error of the API returns HTTP 400 or 422. | The connector ends with `InvalidAttributeValueException`, the same as `connector-agentgateway`. |
| Apply replaces the whole `spec`. A field that is not sent is removed. | Update reads the entry, applies the changes to its `spec` and sends the whole `spec` back. Fields that the connector does not map stay. |
| Apply on an existing entry answers `configured`, or `unchanged` when nothing changed. The tag stays `latest`. | Both are a success of update. |
| The API has no version check. | A change of another client between the read and the apply of an update is overwritten. |

Delete removes the entry from the catalog. The registry marks it as deleted, and it is no longer listed, even with
`includeTerminating=true`. The same name can be created again. A running agent is not affected.

The registry does not check references on delete. A prompt or a skill that an agent uses can be deleted, and the
agent then keeps a name that points to nothing. midPoint has to remove the reference or keep the entry.

## Configuration

| Property | Value |
|---|---|
| `baseAddress` | Base address of the agentregistry API without `/v0`, for example `http://localhost:12121` |
| `restTokenValue` | Empty. The API of the local test environment has no authentication. |
| `trustAllCertificates` | `false` by default. It matters only for a registry behind HTTPS with its own CA. |

The SCIMREST framework trusts every certificate by default. The connector turns the check on in
`AgentregistryConfiguration`, so a resource has to turn it off on purpose.

All other settings are hidden in `configurationOverride.properties`. ConnId uses that file only to hide properties
marked `ignore`. Other values in it are not applied, so the test endpoint is set in `AgentregistryConfiguration`.
The test operation reads `/v0/health`.

## Building

Requirements: Java 21, Maven 3.9 and access to `nexus.evolveum.com`, or the SCIMREST framework installed in the local
Maven repository. The connector is built against SCIMREST `0.4.0-SNAPSHOT` and ConnId `1.7.2.0`, the ConnId
version of midPoint 4.12.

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
| `ConfigurationTest` | Defaults of the configuration: certificates are checked, the test endpoint is set. |
| `SchemaSmokeTest` | The five object classes and their attributes are in the schema. The creatable and updatable attributes of `Agent`, `Prompt`, `Skill` and `McpServer` are exactly the ones of `CatalogKind`, no attribute of `Deployment` is writable. |
| `MockSmokeTest` | Search, lookup by UID and search by name for all object classes against WireMock, the prompt and skills of an agent, the `targetKind` filter, `404` as no result, the test operation, no credentials sent. |
| `LongListTest` | Lists from 0 to 500 entries are read with one request, and every entry is returned once. A list with a `nextCursor` ends with an error. |
| `WriteMockTest` | Create, update and delete of `Agent`, `Prompt`, `Skill` and `McpServer` against WireMock: request body, whole `spec` on update, existing entry, rejected entry, validation error, invalid name, read-only attributes and attributes of another class, no rename, unknown entry, read-only `Deployment`. |
| `LiveSmokeIT` | Reads against a running registry, and create, update, read and delete of a test prompt, skill, MCP server and agent, in the `live-tests` profile. |

The WireMock responses in `src/test/resources/fixtures/` were recorded from the local test environment
(repository `agent-management`). They contain no secrets. The skill and the agent that uses it were recorded with a
temporary entry `connector-write-check`, which was deleted afterwards. The MCP server and the answers of an update were
recorded the same way on 2026-12-21.

### Live tests

The live tests need `AGENTREGISTRY_BASE_URL` and skip themselves when it is not set.
`catalogEntriesAreCreatedChangedAndDeleted` writes to the catalog. It creates a prompt, a skill, an MCP server and an
agent that uses them, all named `connector-live-test`, changes them and deletes them at the end, also when it fails.
The skill has no repository, so the registry does not contact any Git server. The tests need only the MCP servers of
the installation guide and do not depend on any agent in the catalog.

```sh
kubectl -n agentregistry port-forward svc/agentregistry 12121:12121
AGENTREGISTRY_BASE_URL=http://localhost:12121 mvn -P live-tests verify
```

## Limitations

| Limitation | Reason |
|---|---|
| Remote MCP servers only | The connector writes `transport` and `url` of a remote server. A server started from a package cannot be created, and its package is kept on update. |
| No rename | `__NAME__` is derived from `__UID__` by the framework and stays marked as updatable in the schema. The connector accepts only the current name. |
| Last write wins on update | The API has no version check. |
| Short race on create | Between the check and the apply, another client can create the same entry. The apply then changes it, and the connector reports `AlreadyExistsException`. |
| No Git credentials for skills | `credentialsRef` of a skill repository is neither read nor written. A skill created by the connector has no credentials, so the registry can read only a repository that needs none. |
| No authentication | The registry API of the local test environment has none, so anyone who reaches the API can write. |
| Default namespace of the registry only | The local test environment uses only the default namespace. |
| At most 500 objects of each class | All lists are read in one page with `limit=500`. Paging by `nextCursor` is not implemented. A longer list ends with an error. An incomplete list would be dangerous, because midPoint takes the missing entries for deleted ones. |
| Latest tag only | Older tags of a catalog entry are not read. |
| No `Model` object class | In agentregistry 0.5.0 a `Model` entry accepts only the provider `bedrock`. The models of the local test environment (OpenAI compatible and Ollama) cannot be added, so there is nothing to read and test. |
| Remote MCP servers only | `transport` and `url` come from `spec.remote`. Servers started from a package have no such fields. |

## Connector layout

```
src/main/java/.../agentregistry/
  AgentregistryConnector.java      adds the Java create and update to the Agent, Prompt, Skill and McpServer handlers
  CatalogKind.java                 writable kinds, their attributes and the place of each attribute in spec
  CatalogCreate.java               create of a catalog entry through /v0/apply
  CatalogUpdate.java               update of a catalog entry: read, change spec, /v0/apply
  CreateAttributes.java            reads the attributes of a create request
  UpdateDeltas.java                applies the attribute deltas of an update to the values that were read
  WritableHandler.java             object class handler with extra create and update operations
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
    delete.yaml                    deletes the latest tag of an MCP server
  objects/Deployment/
    schema.yaml                    attributes mapped with JSONPath
    search.all.yaml                lists the deployments
    search.id.yaml                 reads one deployment by name
    search.custom.groovy           search by targetKind
```
