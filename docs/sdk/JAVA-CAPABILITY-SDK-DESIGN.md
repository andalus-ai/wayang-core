# Java Capability SDK — architecture and integration design

> **Status: proposed architecture.** This document defines the intended contract boundaries and integration sequence. It does not claim that a Java Capability SDK, algorithm registry, connector catalog, or Aljabr adapter has been implemented or released.

## 1. Purpose

Wayang should expose a coherent, Java-first capability ecosystem spanning enterprise connectors, data processing, numerical computing, statistics, machine learning, NLP, document intelligence and reusable AI capabilities.

The goal is not to implement every algorithm or database driver inside Wayang. The goal is to let independently maintained Java implementations participate through stable, typed contracts and be composed into reusable atomic and composite capabilities.

The ecosystem has four distinct concerns:

1. **Contract:** what a capability does, its inputs/outputs, compatibility and requirements.
2. **Implementation:** the Java library or adapter that performs the work.
3. **Composition:** how atomic capabilities are assembled into reusable higher-level capabilities.
4. **Packaging and activation:** how selected contributions and their transitive requirements become a deployable artifact.

Wayang Core owns portable contracts and metadata. Wayang owns authoring, validation, composition, compilation, dependency closure and runtime integration. Aljabr owns computational semantics and implementations in its domain. External Java libraries may be wrapped behind Aljabr- or Wayang-owned contracts after license, JDK, correctness and dependency review.

## 2. Ecosystem ownership

| Project / layer | Owns | Must not own |
|---|---|---|
| Wayang Core | Java-neutral-to-host contracts, identifiers, descriptors, schemas, API compatibility and test fixtures | Workflow engine, Studio, runtime activation, vendor implementations |
| Wayang | Capability authoring, workflow composition, validation, compilation, package resolution, release locks and host adapters | Duplicate math/ML engines, Andalus agent runtime, Gamelan durable execution |
| Aljabr | Java-native numerical, tensor, linear algebra, scientific and ML computation APIs and providers | Wayang workflow semantics, plugin marketplace, agent serving lifecycle |
| AQLI | Inference serving, model/session lifecycle, scheduling and production inference APIs | General-purpose workflow composition |
| Tafkir | Training/adaptation workflows, dataset orchestration and experiment policy | Reimplementing Aljabr's numerical primitives |
| Andalus | Agent execution, tools, model routing, memory and agent lifecycle | Wayang's general-purpose computational SDK |
| Gamelan | Durable workflow execution, scheduling and run lifecycle | Capability catalog or mathematical algorithms |

Wayang adapters may call Aljabr directly when runtime compatibility permits. They must not make Core depend on Aljabr or expose Aljabr implementation classes as portable contract types.

## 3. Vocabulary: package, contribution, capability, component and implementation

These terms must not be conflated.

- **Package:** immutable distributable and lifecycle unit with publisher, version, compatibility, license, dependencies and artifact digest. A package can contain multiple contributions.
- **Contribution:** independently addressable item declared by a package. Examples include a connector, operator, provider, schema, UI metadata bundle or composite capability.
- **Capability contract:** semantic promise made by a contribution, such as vector storage, text embedding, matrix decomposition or relational query access.
- **Component:** Wayang's executable workflow capability and existing runtime/compiler concept. A contribution may provide one or more components, but not every contribution must be an executable component.
- **Node:** workflow-facing representation. It may reference a component or a native BPMN/DMN/EIP construct; it is not itself a package or implementation.
- **Implementation/provider:** concrete Java code or external service adapter that satisfies a capability contract.
- **Composite capability:** a contribution that declares and binds other capabilities through versioned dependencies; it reuses them rather than copying their implementation.

A PostgreSQL connector and a linear-regression operator can both be contributions, but they do not have the same invocation semantics. Share the package, identity, compatibility, discovery and dependency model; use kind-specific contracts for behavior.

## 4. Contribution taxonomy

The taxonomy is open-ended. New families must not require adding a hard-coded enum value or modifying the Core registry. Use stable namespaced identifiers and an extensible kind token, with schema validation for known fields and explicit extension metadata for future kinds.

| Contribution kind | Responsibility | Examples |
|---|---|---|
| connector | Integrate an external system or protocol | PostgreSQL, MySQL, MongoDB, Qdrant, S3, Kafka, REST, Salesforce |
| operator | Perform a reusable transformation or computation | Filter, join, matrix multiplication, regression, clustering, tokenization |
| provider | Supply a replaceable implementation for a capability | Vector store provider, embedding provider, compute backend, model provider |
| schema | Define reusable data/configuration contracts | Dataset schema, feature schema, model input/output schema |
| format | Read/write a data or model representation | CSV, JSON, Parquet, Arrow, ONNX, Safetensors |
| trigger | Start work from an external event or schedule | Kafka event, webhook, timer, database CDC |
| policy | Supply declarative evaluation or governance rules | Data masking, quality constraints, execution policy |
| ui-metadata | Contribute renderer-neutral authoring metadata | Forms, icons, categories, inspector descriptors |
| worker | Supply an isolated executable implementation | JVM worker image or remote worker service |
| composite | Compose other versioned contributions | RAG, ML pipeline, Data Integration pipeline |
| mode / solution | Package a user experience or curated product solution | Data Integration mode, Content Intelligence solution |

The package kind is separate from contribution kind. A connector collection can contain many connector contributions; a composite package can contain operators and providers; a mode package can contribute UI metadata and curated composites.

Do not make a new Maven module for every contribution or algorithm. Module boundaries follow dependency direction, reuse and independently consumable artifacts.

## 5. Capability contract model

A capability descriptor should express:

- stable capability ID and semantic version;
- contribution kind and category/family;
- human-readable name and description;
- typed input and output port descriptors;
- data type identifiers and schema references;
- configuration schema and secret/connection reference requirements;
- declared dependencies and capability requirements;
- supported execution forms and resource requirements;
- compatibility ranges for SDK/API, runtime and implementation;
- determinism, streaming, batching and side-effect characteristics where relevant;
- lifecycle and resource ownership expectations;
- permissions requested by the implementation;
- provenance and implementation identity.

The descriptor is metadata, not executable authority. Runtime hosts must validate and authorize before activation.

### 5.1 Data and port contracts

Use stable, namespaced type identifiers and schema references rather than Java class names as public data identity. A Java implementation may use records, arrays, buffers, tensors or domain classes internally; those types must be mapped to portable schemas at component boundaries.

Port metadata should distinguish:

- scalar/value data;
- tabular datasets and streams;
- tensor/array data;
- files and object references;
- model and embedding references;
- event envelopes;
- control signals and completion results.

Do not require every payload to be copied into JSON. Large data should use explicit handles/references or a negotiated binary/columnar representation with ownership, lifetime, size and security rules. The portable contract must describe the logical schema and reference semantics.

### 5.2 Execution contract

The author API should define a narrow execution context containing only stable host services, for example:

- typed input access and output emission;
- cancellation and deadline;
- bounded logging/diagnostics;
- metrics/tracing correlation;
- approved connection and secret references resolved by the host;
- resource and temporary-file lifecycle;
- capability lookup limited to declared dependencies.

Do not expose Quarkus CDI, Mutiny, Panache, Hibernate, Wayang internal compiler classes, Andalus runtime classes or Gamelan execution internals from the portable API.

Execution contracts must define whether an operation is stateless/stateful, idempotent, deterministic, streaming, batch-oriented and safe to retry. Gamelan owns durable retries; a capability must not silently create a competing retry loop.

## 6. Java SDK layers

The target Java authoring experience should be layered, not one large API artifact.

1. **Model/API layer:** immutable descriptors, typed IDs, data types, ports, configuration and compatibility.
2. **Author API:** interfaces and annotations/builders used by Java authors to declare contributions and implement operators/connectors/providers.
3. **Host SPI:** discovery and activation hooks implemented by a Wayang host. Keep this separate from the author-facing API.
4. **Testkit:** reusable descriptor validation, contract fixtures, fake contexts and conformance tests.
5. **Adapters:** optional integrations for Aljabr, JDBC, messaging, storage, NLP and other implementation libraries.
6. **Worker contract:** language-neutral invocation envelopes for isolated/remote execution; not a Java-only wire format.

The first SDK slice should be intentionally small: descriptor model and author API for one stateless operator and one connector/provider example, followed by conformance tests. Avoid designing every lifecycle hook before real implementations require it.

## 7. Aljabr integration

Aljabr is the preferred computational foundation for numerical and ML capabilities where its actual source and test maturity supports the required behavior. Wayang should not duplicate Aljabr algorithms.

Candidate mapping:

| Wayang capability family | Aljabr ownership / integration | Wayang contribution examples |
|---|---|---|
| Numerical computing | Aljabr numerics, linear algebra, tensor and compute APIs | Matrix/vector operators, numerical transforms |
| Statistics | Aljabr statistical APIs when implemented and validated | Descriptive statistics, inference and regression components |
| Classical ML | Aljabr ML algorithms when supported and tested | Classification, clustering, anomaly detection operators |
| Deep learning | Aljabr tensor/NN/autograd/backend capabilities at their verified maturity | Model execution and inference components |
| NLP foundations | Aljabr tokenizer, tensor and model primitives where applicable | Text processing and NLP workflow operators |
| Embeddings | Aljabr model execution or AQLI/Andalus model providers according to ownership | Embedding provider adapters |
| DataFrames / tabular | Use a selected Java implementation or Aljabr extension only after API and ownership review | Dataset source, transform and sink components |
| Storage / databases | Java drivers and official clients; Wayang owns connector adapters | JDBC, document, graph, vector, object-store connectors |
| Messaging / CDC | Java clients and protocol libraries | Kafka, Pulsar, RabbitMQ, CDC connectors |

This table is a target mapping, not a support matrix. Aljabr's source inventory identifies statistics, broad classical ML, scientific domains and DataFrame APIs as areas requiring further source-level validation. A module name or roadmap entry does not mean production-ready support.

### 7.1 Java baseline compatibility

Wayang Core currently targets Java 17. Aljabr documents Java 25 as its baseline. Therefore:

- Core contracts remain Java 17-compatible and must not depend on Aljabr.
- Do not add an Aljabr dependency to the Core model or portable author API.
- A direct in-process Aljabr adapter is permitted only in a Wayang runtime profile whose JDK and dependency graph satisfy Aljabr's published requirements.
- If the deployed Wayang runtime cannot meet that baseline, use a separately packaged worker or versioned service boundary; do not disguise an incompatible classpath as an optional dependency.
- A future baseline change requires an explicit cross-repository compatibility decision and consumer verification.

## 8. Atomic and composite composition

Atomic capabilities should be independently useful and reusable. Composite capabilities declare exact dependency IDs and compatible version ranges. The composite may provide orchestration/configuration, but it must not duplicate the atomic implementation.

Example: a RAG composite may require document parsing, chunking, embedding generation, vector storage, retrieval, optional reranking and an Andalus/AQLI model invocation capability. It should bind to abstract capability contracts and allow multiple compatible providers.

Example: a statistical analysis composite may require dataset access, missing-value handling, descriptive statistics, a selected statistical procedure and result serialization. It should not embed another copy of matrix decomposition or regression if an existing compatible provider is available.

A resolver must:
- select exact compatible versions deterministically;
- reject cycles, missing mandatory dependencies, incompatible ranges and duplicate ownership;
- include optional dependencies only when explicitly selected or required by a selected feature;
- record the selected implementation/provider and artifact digest;
- produce a lock that binds package, contribution, component and artifact identities;
- preserve provenance from the requested root capability to every resolved dependency.

A package dependency is not automatically a runtime dependency. Design-time metadata, build-time tooling, runtime code, worker images and deployment-only resources must be classified separately.

## 9. Runtime and packaging profiles

The same capability contract may be implemented as:

- embedded trusted Java code;
- build-time packaged Quarkus extension;
- isolated local worker;
- remote worker/service.

Do not promise arbitrary dynamic loading in Quarkus native images or Flutter AOT UI modules. UI contributions should be renderer-neutral metadata or build-time packaged UI modules. Remote execution is the portable isolation path and requires the existing worker-contract design gates.

Release compilation must include only the dependency closure required by selected workflow roots, selected providers and the target profile. A connector-only workflow must not pull ML, NLP, BPMN or every mode's runtime modules.

## 10. Candidate capability catalog

The following is a planning taxonomy, not a commitment to ship every integration in the first release.

### Storage and database connectors
Relational (PostgreSQL, MySQL, MariaDB, Oracle, SQL Server); embedded/analytical (SQLite, H2, DuckDB); document (MongoDB, Couchbase); key-value (Redis, Valkey); wide-column (Cassandra, ScyllaDB); graph (Neo4j, ArangoDB); time-series (InfluxDB, TimescaleDB, QuestDB); search (OpenSearch, Elasticsearch, Solr); object storage (S3-compatible, MinIO, Azure Blob, GCS); lake/table formats (Iceberg, Delta Lake, Hudi).

### Vector and retrieval providers
pgvector, Qdrant, Milvus, Weaviate, Chroma, Pinecone, Redis vector search, MongoDB Vector Search and OpenSearch vector search. Treat these as implementations of a common vector-store capability only where their filtering, hybrid search, metadata, consistency and collection semantics can be mapped without loss.

### Data engineering
JDBC, CDC/Debezium, Kafka, Pulsar, RabbitMQ, NATS, MQTT, REST/GraphQL/SOAP, SFTP, CSV, JSON, XML, Avro, Parquet, Arrow, data validation, schema evolution, transformations, joins, windowing and quality checks.

### Numerical, statistical and scientific computation
Linear algebra, matrix decompositions, solvers, probability distributions, descriptive/inferential statistics, hypothesis testing, regression, resampling, optimization, time-series analysis, Monte Carlo and scientific simulation. Aljabr is the primary owner for computational semantics where implemented.

### Machine learning and AI
Feature transforms, classification, regression, clustering, dimensionality reduction, anomaly detection, model evaluation, tensor operations, neural-network primitives, model loading and inference adapters. Aljabr owns computation; AQLI owns serving lifecycle; Andalus owns agent execution.

### NLP and document intelligence
Tokenization, normalization, language detection, text vectorization, NER, sentiment/classification, embedding, reranking, OCR, PDF/DOCX/HTML parsing, speech recognition and translation. Expose atomic operators and providers; compose ingestion/retrieval workflows separately.

### Enterprise and governance
Email, CRM, ERP, ITSM, identity, secrets, authorization policy, audit, lineage, masking, observability and notification connectors. Keep tenant policy and authorization enforcement in the host/product layer.

## 11. Security, governance and supply chain

- Treat manifests, descriptors, configuration and remote responses as untrusted.
- A package's permission declaration is a request, never a grant.
- Resolve credentials only through host-approved connection/secret references.
- Do not place secrets or tenant data in package metadata, logs or provenance.
- Verify publisher, artifact digest, license, compatibility, dependency closure and revocation before activation.
- Never treat in-process third-party Java code as sandboxed.
- Apply resource limits, deadlines, cancellation and bounded payloads to computational workloads.
- Record implementation/provider version and algorithm version for reproducibility.

## 12. Implementation sequence and acceptance gates

| Stage | Deliverable | Exit evidence |
|---|---|---|
| 0 | Cross-repository source and JDK compatibility inventory | Actual Aljabr/Wayang modules, maturity, licenses, JDKs and published artifacts verified |
| 1 | Capability vocabulary and descriptor design | ADR, examples, open-kind compatibility and schema governance reviewed |
| 2 | Minimal Java author API | One operator and one connector/provider example compile against Core API |
| 3 | Conformance testkit | Descriptor, lifecycle, error, cancellation and compatibility tests pass |
| 4 | Aljabr adapter spike | One numerics/linear-algebra operator uses an actually supported Aljabr artifact; correct JDK profile tested |
| 5 | Atomic connector fixtures | PostgreSQL, Qdrant, object storage and Kafka examples with no unrelated runtime dependencies |
| 6 | Composite fixture | RAG or statistical pipeline reuses declared atomic capabilities and resolves deterministically |
| 7 | Publisher integration | Package/contribution/artifact locks and provenance are linked; generated runtime dependency closure is measured |
| 8 | Marketplace and ecosystem | Catalog, publishing, signing, moderation and third-party author workflow are added after contracts stabilize |

Do not implement a long list of connectors before the contracts and release resolver can prove reuse and minimal packaging.

## 13. Non-goals for the initial SDK

- Reimplementing numerical, ML or NLP libraries already owned by Aljabr or mature Java projects.
- Shipping every database, vector store, cloud service or algorithm at once.
- Making Python a required execution dependency.
- Forcing all contributions into a Java JAR or one Maven module.
- Making every contribution a workflow component.
- Introducing a second package resolver or artifact lock pipeline.
- Making Wayang Core depend on Aljabr, AQLI, Andalus or Gamelan.
- Claiming production readiness from interfaces, descriptors, module names or examples alone.
