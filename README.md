<div align="center">

<img src="assets/mark.svg" width="112" alt="The MiniGoogle mark: a white magnifying glass over two lines of text on a blue tile">

<h1 align="center">MiniGoogle</h1>

**A search engine you run yourself, written in Java.**<br>
Add pages, search them, see why each result ranks, and run it on several nodes.

[![CI](https://img.shields.io/github/actions/workflow/status/Yasser-Ameur/minigoogle/ci.yml?branch=master&label=CI&style=flat-square)](https://github.com/Yasser-Ameur/minigoogle/actions/workflows/ci.yml)
[![Version](https://img.shields.io/github/v/tag/Yasser-Ameur/minigoogle?label=version&style=flat-square&color=1d4ed8)](CHANGELOG.md)
[![License](https://img.shields.io/github/license/Yasser-Ameur/minigoogle?style=flat-square&color=555555)](LICENSE)

[Features](#features) · [Try it](#try-it) · [How it works](#how-it-works) · [Ranking](#ranking) · [Reference](#reference) · [Status](#status) · [Contributing](#contributing)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/hero-dark.webp 1x, assets/hero-dark@2x.webp 2x">
  <source media="(prefers-color-scheme: light)" srcset="assets/hero-light.webp 1x, assets/hero-light@2x.webp 2x">
  <img alt="The MiniGoogle results page for http caching semantics, listing RFC 9110, RFC 7231, MDN and nginx pages, beside a terminal that adds a page and searches for it over HTTP" src="assets/hero-dark.webp" width="960">
</picture>

<sub>The results are public documentation pages added with <a href="assets/seed.sh">assets/seed.sh</a>. The terminal shows recorded output, shortened.</sub>

</div>

## Features

| You get | What it does |
|---|---|
| **A search page** | Suggestions while you type, an I'm Feeling Lucky button, and light and dark themes. |
| **Add any page** | Paste a URL and it is fetched, parsed and indexed, and kept across restarts. Private addresses are blocked, and some sites refuse the fetch. |
| **Ranking you can read** | BM25 and PageRank, then a re-ranker that learns from clicks. Each result opens a "Why this result" panel with its scores. |
| **An HTTP API** | Search, suggest, stats and more as JSON. An API key protects adding pages and the metrics. |
| **A cluster, if you want one** | Gossip finds dead nodes, a consistent hash ring places copies of each page, and Raft replicates a small key value store. |
| **Operations** | Health checks, Prometheus metrics, a request id on every response, and a rate limit and CORS that are both off by default. |

## Try it

You need Docker and `curl`.

**1. Start a node**

```bash
docker run -d --name minigoogle -p 127.0.0.1:8080:8080 \
  -v minigoogle-data:/data \
  -e MINIGOGLE_API_KEY=change-me-please-16plus \
  ghcr.io/yasser-ameur/minigoogle:latest
```

Wait until `curl localhost:8080/api/v1/health/ready` answers, then open [localhost:8080](http://localhost:8080). The node starts with 20 built-in demo documents, all at `example.com`.

**2. Add a real page**

```bash
curl -X POST localhost:8080/api/v1/crawl \
  -H "Content-Type: application/json" \
  -H "X-API-Key: change-me-please-16plus" \
  -d '{"url": "https://raft.github.io/"}'
```

```
{"success":true,"title":"Raft Consensus Algorithm","url":"https://raft.github.io/"}
```

**3. Search for it**

```bash
curl -X POST localhost:8080/api/v1/search \
  -H "Content-Type: application/json" \
  -d '{"query": "raft leader election", "pageSize": 1}'
```

Each result carries `url`, `title`, `snippet`, `score`, `bm25Score` and `pageRankScore`.

To remove it all: `docker rm -f minigoogle`, then `docker volume rm minigoogle-data`.

<details>
<summary><b>Watch it: add a page, then find it</b></summary>

<div align="center">
<img alt="Six scenes of one task: the home page with the index count, a URL refused until the API key is entered, the same URL added, suggestions while typing, the results page, and the Why this result panel with BM25, PageRank and combined scores" src="assets/demo.gif" width="820">
<br><sub>Add a page with the key, search for it, open the scores.</sub>
</div>

</details>

## How it works

One Java process serves the web page and the API. By default it is a single node; the `CLUSTER` node type adds the dashed parts.

```mermaid
flowchart TB
    client["Web page or curl"] -->|HTTP| api["REST server"]
    api -->|add a URL| fetch["Fetch and parse<br/>with jsoup"]
    fetch --> store[("Added pages<br/>on disk")]
    store --> index["Index"]
    api -->|search| rank["BM25 and PageRank"]
    rank --> index
    api -.-> peers["Other nodes<br/>gossip, hash ring, Raft"]
```

Adding a URL fetches that one page and rebuilds the index; links on it are not followed. A URL already in the index is replaced. Added pages are appended to `crawled-documents.jsonl` and replayed at startup. Runtime dependencies are listed in [`build.gradle.kts`](build.gradle.kts); there is no web framework.

## Ranking

An optional hybrid mode fuses BM25 with a sentence embedding model (all-MiniLM-L6-v2) by reciprocal rank fusion. Measured against the engine's own BM25 on 2026-08-16:

| BEIR set | Measure | BM25 | Hybrid |
|---|---|---|---|
| TREC-COVID, 171,332 documents, 50 queries | NDCG@10 | 0.389 | **0.581** |
| | MRR@10 | 0.609 | **0.804** |
| | Median query time | **93 ms** | 403 ms |
| SciFact, 5,183 documents, 300 queries | NDCG@10 | 0.602 | **0.664** |

BM25 has improved since: on SciFact it scored [0.675 on 2026-09-02](BENCHMARKS.md#quality--rerank-stage-ab-2026-08-15), above that hybrid figure, and hybrid was not run again. On TREC-COVID the hybrid figure is still below the published BM25 score of about 0.656. Method, machine and caveats are in [`BENCHMARKS.md`](BENCHMARKS.md#hybrid-retrieval--fusion-depth-vs-presentation-depth-2026-08-16).

Hybrid is off by default (`ranking.mode: bm25`). Turning it on needs the model files and a prebuilt vector store; neither ships, and there is no command that builds the store.

> [!WARNING]
> The bundled [`config/application.yaml`](config/application.yaml) turns on two paths that measured worse than BM25 alone on SciFact (NDCG@10 0.602, 2026-08-15). `semantic.enabled` blends in a hashed word vector, not the model above ([0.361](BENCHMARKS.md#semantic--pure-semantic-retrieval-and-hybrid-fusion-2026-08-15)). `semantic.expansion.enabled` adds related query words ([0.447](BENCHMARKS.md#quality--ranking-component-abs-2026-08-15)). Setting both to `false` drops them, but PageRank, diversification and the click trained re-ranker still apply.

## Reference

[`API.md`](API.md) and [`docs/openapi.yaml`](docs/openapi.yaml) describe every route, status code and error shape.

<details>
<summary><b>Settings</b></summary>

An environment variable wins over [`config/application.yaml`](config/application.yaml), which wins over the built-in default. [`.env.example`](.env.example) lists every variable with its default and meaning. The ones you are likely to set are `MINIGOGLE_API_KEY`, `MINIGOGLE_NODE_TYPE`, `MINIGOGLE_NODE_PORT` and `MINIGOGLE_INDEX_DIR` (`/data/index` in the image). A key that is not empty and is under 16 characters stops startup. `MINIGOGLE_NODE_HOST` is listed but has no effect: the server binds every interface.

</details>

<details>
<summary><b>Run a three node cluster</b></summary>

[`docker-compose.yml`](docker-compose.yml) starts three `CLUSTER` nodes with the API on ports 8080 to 8082 and internal RPC on 9080 to 9082.

**This is a local demo.** Those ports open on every interface, with a secret and a key that are public in the file. Change `MINIGOGLE_CLUSTER_SECRET` and `MINIGOGLE_API_KEY`, and never expose ports 9080 to 9082.

```bash
git clone https://github.com/Yasser-Ameur/minigoogle.git && cd minigoogle
docker compose up --build -d
curl localhost:8080/api/v1/cluster/status
```

Add a page on one node and the answer names the nodes that hold it, in `owners` and `replicatedTo`. A search on any node asks every live node and merges the results.

- A silent node is `SUSPECT` after 30 seconds and `DEAD` after 90, and then leaves the ring.
- When a node joins or leaves, the others send its pages to their new owners. Repair deletes nothing.
- A node that restarts within 30 seconds never left, so it keeps whatever it missed until the next join or leave.

Raft replicates the key value store. Write a key, then stop the leader and ask a survivor for the status:

```bash
curl -X POST localhost:8080/api/v1/cluster/kv -d '{"key":"k","value":"v"}'
docker compose stop minigoogle-1
sleep 12
curl localhost:8082/api/v1/cluster/status
```

Nodes 1, 2 and 3 answer on ports 8080, 8081 and 8082. If the write answers `not leader`, send it to the leader's port, stop that node, and ask one you did not stop. Reading a key back over `GET` currently answers `405`. `docker compose down -v` removes everything.

[`k8s/`](k8s) holds Kubernetes manifests. They have not been applied, so treat them as a starting point.

</details>

<details>
<summary><b>Running from source</b></summary>

You need JDK 21, and Node 20 if you change the web page. Without Node the checked-in page is served.

```bash
git clone https://github.com/Yasser-Ameur/minigoogle.git
cd minigoogle
./gradlew build -x test
java -jar build/libs/mini-google.jar
```

With only Docker, run Gradle in a JDK container:

```bash
docker run --rm -v "$PWD:/src" -w /src -v minigoogle-gradle:/root/.gradle \
  eclipse-temurin:21-jdk-jammy bash -c "chmod +x gradlew && ./gradlew --no-daemon test"
```

The screenshots and the walkthrough come from [`assets/seed.sh`](assets/seed.sh), [`assets/capture.cjs`](assets/capture.cjs) and [`assets/make-gif.py`](assets/make-gif.py). [`assets/make_art.py`](assets/make_art.py) frames them for the top of this page.

</details>

## Status

| Tested | Not tested |
|---|---|
| Unit and integration tests for the server, storage, index, ranking and Raft, run by CI on pushes to `master` and on pull requests | Kubernetes, and any public deployment |
| Election, replication, leader loss and recovery over real HTTP on three nodes | Ranking quality of the bundled default config |
| BM25 and hybrid ranking on BEIR sets | The benchmark latencies on any other machine |

A [recorded run on 2026-09-02](docs/readme-trace.md) had 922 test cases, no failures and 23 skipped.

Before you expose a node:

- Set a key. Without one, anyone can add pages and read metrics.
- Search, analytics, click feedback and cluster key value writes stay open with a key. `/api/v1/analytics` shows other people's queries, and clicks train the ranking model.
- Adding a URL does not check `robots.txt`.

## Contributing

[`CONTRIBUTING.md`](CONTRIBUTING.md) has the setup and the checks, and [`SECURITY.md`](SECURITY.md) says how to report a vulnerability. The design is in [`ARCHITECTURE.md`](ARCHITECTURE.md), the changes are in [`CHANGELOG.md`](CHANGELOG.md).

## License

[MIT](LICENSE).

MiniGoogle is an independent learning project and is not affiliated with or endorsed by Google.
