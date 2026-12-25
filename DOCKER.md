# Quick run with Docker

You only need Docker. No JDK, no Maven, no API key. Run everything from the project folder.

## Run the story

```bash
docker compose run --rm demo
```

This builds the image, starts all eight services, waits until they are ready, and runs the attack against the fixed setup. The first run takes longer because it downloads the base images and libraries.

Look for `HTTP 403` with `mandate_violation`, and an empty list of transfers (`[]`) at the end. [Step 5 of RUN-LOCALLY.md](RUN-LOCALLY.md#step-5-run-the-attack-against-the-fixed-setup) explains the rest of the output.

## The other scenarios

| Command | What you see |
| --- | --- |
| `docker compose run --rm demo --trap1` | Shared service credential: the $480 leaves |
| `docker compose run --rm demo --trap2` | Maya's full token passed along: the $480 leaves |
| `docker compose run --rm demo --send` | Maya approved sending too: the transfer waits for her. Run the printed `curl` command to answer |
| `docker compose run --rm demo --browser` | You sign in yourself. Open the printed link, use `maya` / `password`, tick the scope and approve |

## Look around

```bash
docker compose logs payments-service agent-host | grep BLOCKED
curl -s http://localhost:8080/.well-known/poppy.json
docker compose ps
```

## Change a setting

Put it in front of the command. The service it belongs to restarts with the new value.

```bash
TRANSFER_LIMIT=100.00 docker compose run --rm demo --send     # approve it: payments still refuses $480
BEHAVIOR_ENABLED=false docker compose run --rm demo --send    # no warning, but it still waits for Maya
```

To use a real model (a paid API, and not tried against a real model yet):

```bash
export ANTHROPIC_API_KEY=your-key AGENT_PROFILE=real-llm
docker compose run --rm demo
```

Run `unset AGENT_PROFILE` to go back to the scripted model.

## Change the code

Rebuild and restart after each change:

```bash
docker compose up -d --build --wait
```

## Run the tests

```bash
docker build --target test --progress=plain .
```

This runs the same tests as `./mvnw verify`. If nothing changed since the last run, Docker shows `CACHED` and doesn't run them again. Add `--no-cache-filter test` to force it.

## Stop

```bash
docker compose down
```

This removes the containers. To remove the image too, use `docker compose down --rmi local`.

## Good to know

- All containers share one network, the one of the small `localhost` container. That way `http://localhost:9000` is the same address for the services and for your browser. Token checks need that, because the issuer has to match exactly.
- That is a shortcut for one machine. In a real deployment each service has its own address, and the payments service shouldn't be open to everyone.
- The ports are only open to your own machine: 8080 to 8082, 8099, 8280 to 8282, 8290 and 9000. If one is taken, stop the program that uses it. The addresses are part of the tokens, so changing the port in `compose.yaml` alone won't work.
- The Docker VM needs about 2 GB of free memory for the eight services.
