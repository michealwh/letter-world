# Letter World

A multiplayer side-scrolling platformer. Players pick a name, walk and jump along a long town wall, read the notes other players pinned there, and pin their own. Notes are saved on the server, so they stay on the wall for everyone who visits later.
<p align="center">
<img width="600" alt="image" src="https://github.com/user-attachments/assets/51bc919b-d0e3-4905-b86c-ffe2f3acef08" />
</p>

- **Server:** Java 21, Spring Boot 3.5 (built with Maven), WebSockets, Redis, OpenAI API for optional note ideas
- **Client:** Phaser 3
- **Ops:** Docker, k3s on AWS EC2, Prometheus, Grafana

I wrote the Java backend myself: the Redis sync between replicas, presence and crash handling, and note storage. I used AI assistance for the Phaser client, the Grafana dashboards, and parts of the WebSocket handling.

## How it works

```
 browsers ──WebSocket──▶ load balancer
                          │        │        │
                       game-1   game-2   game-3        Spring Boot replicas
                          │        │        │
                          └──── Redis ──────┘          notes, who's online, pub/sub
```

Each player keeps one WebSocket open to whichever game server the load balancer picked. The game servers never talk to each other directly. Everything they share goes through Redis:

| Redis key | What it holds |
|---|---|
| `lw:notes` | Every note. This is the permanent store. |
| `lw:players` | Who's online and where they are |
| `lw:usernames` | Taken names, so names are unique across servers |
| `lw:instance:<id>` | A heartbeat for each server |
| `lw:events` | Pub/sub channel that keeps the servers in sync |

**Staying in sync.** When something happens on one server (a player joins, leaves, moves or pins a note), it sends the update to its own players and publishes it to Redis. The other servers receive it and pass it on to their players. Movement is batched into one update about 15 times a second.

**Handling crashes.** Each server refreshes its heartbeat in Redis every 5 seconds. If a server dies, its heartbeat expires, and another server removes its players and frees their names. The players' browsers reconnect automatically to a healthy server and keep their position.

**Note ideas (optional).** A player can ask for three note ideas while writing. The server sends nearby notes to the OpenAI API and returns three short suggestions. Only the server talks to OpenAI, so the API key never reaches the browser. Requests are rate limited per player and per day. The feature only turns on when `OPENAI_API_KEY` is set.

**Rules the server enforces:** names are unique and 3–16 characters, notes are 1–500 characters, one note per player every 10 seconds, notes can't overlap, and positions are kept inside the world.

## Play it locally

You need Docker.

```bash
docker compose up --build
```

- Game: http://localhost:8080
- Grafana: http://localhost:3000 (admin / admin)

This starts Redis, two game servers behind a load balancer, Prometheus and Grafana. Open the game in two browser windows. The server name in the top-left corner shows which server each window is on.

To turn on note ideas, create a `.env` file next to `docker-compose.yml` containing `OPENAI_API_KEY=your-key`. The `.env` file is in `.gitignore`.

## Controls

| Action | Keyboard |
|---|---|
| Walk | ← → or A D |
| Jump | Space, ↑ or W |
| Drop through a ledge | ↓ or S |
| Write a note | N |
| Read a nearby note | E, or click the note |

Touch controls work on phones.

## Monitoring

Each server exposes Prometheus metrics: players online, notes created, messages per second, and the latency of Redis pub/sub and of the WebSocket round trip. The Grafana dashboard charts them.

## Deploying

See [DEPLOY.md](DEPLOY.md).

## Project layout

```
server/                         Spring Boot app (also serves the game client)
  src/main/java/com/letterworld/
    game/GameWebSocketHandler   handles WebSocket messages and broadcasting
    game/EventBus               Redis pub/sub between servers
    game/PlayerRegistry         who's online, unique names
    game/NoteService            saving and loading notes
    game/PresenceJanitor        heartbeats and crash cleanup
    ai/NoteIdeaService          note ideas from the OpenAI API
    metrics/GameMetrics         Prometheus metrics
  src/main/resources/static/    Phaser client
docker-compose.yml              local setup
deploy/                         Kubernetes and Grafana config
```
