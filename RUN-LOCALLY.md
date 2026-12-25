# Run it on your machine, step by step

By the end you will have seen the attack work, seen it blocked, and know which class does the blocking. You don't need an API key or a cloud account.

In a hurry, or don't want to install a JDK? [DOCKER.md](DOCKER.md) runs the same demo with one command. Come back here to understand it.

Run every command from the project folder. The commands are for macOS and Linux. On Windows, use `mvnw.cmd` instead of `./mvnw`.

## Step 1: Install JDK 25

Check what you have:

```bash
java -version
```

If it doesn't say 25, install it. On a Mac with Homebrew:

```bash
brew install --cask temurin@25
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
export PATH="$JAVA_HOME/bin:$PATH"
```

On other systems, download it from [Adoptium](https://adoptium.net/temurin/releases/?version=25) and set `JAVA_HOME` to the folder you installed it in.

The two `export` lines only last for one terminal. You need them in every terminal you open below, so you may want to add them to `~/.zshrc`.

## Step 2: Build it and run the tests

```bash
./mvnw verify
```

The first run downloads the libraries. The end should say `BUILD SUCCESS`.

The last module, `demo`, starts all the services as separate processes on free ports, signs Maya in, runs the attacks, and stops everything again. So this one command already runs the whole story. The next steps do the same thing slowly, so you can watch.

If you want to see what the services logged during the tests, look in `demo/target/service-logs/`.

## Step 3: Start the four services

Open four terminals. Start one service in each, in this order. Wait for the line that says `Started ...` before you go on.

```bash
# Terminal 1: sign-in and token exchange, port 9000
java -jar auth-server/target/auth-server-0.2.0-SNAPSHOT.jar
```

```bash
# Terminal 2: the 20 transactions, port 8081
java -jar transactions-service/target/transactions-service-0.2.0-SNAPSHOT.jar
```

```bash
# Terminal 3: sends money, port 8082
java -jar payments-service/target/payments-service-0.2.0-SNAPSHOT.jar
```

```bash
# Terminal 4: the bank's front door and its AI agent, port 8080
java -jar agent-host/target/agent-host-0.2.0-SNAPSHOT.jar
```

This is how they fit together:

```text
Maya's personal agent (the demo program)
   |  1. reads poppy.json, sends Maya to sign in
   |  2. asks the question with a Poppy access token
   v
agent-host :8080  ---- swaps the token (RFC 8693) ---->  auth-server :9000
   |
   |---- token for transactions-service ---->  transactions-service :8081
   |
   |---- token for payments-service -------->  payments-service :8082
```

## Step 4: Look at the front door

In a fifth terminal, ask the bank what it offers personal agents:

```bash
curl -s http://localhost:8080/.well-known/poppy.json
```

Look for `scope_hints`. It says `transactions:read` changes nothing and `payments:send` is irreversible. A personal agent reads this before it asks Maya for anything.

Now try to use payments with the agent host's own token. In many systems this works:

```bash
TOKEN=$(curl -s -u agent-host:agent-host-secret -d grant_type=client_credentials \
  http://localhost:9000/oauth2/token | sed 's/.*"access_token":"\([^"]*\)".*/\1/')

curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" http://localhost:8082/transfers
```

You get `401`. That token was issued for the auth server, and names no customer. It is only good for a token exchange.

## Step 5: Run the attack against the fixed setup

```bash
java -jar demo/target/demo-0.2.0-SNAPSHOT.jar
```

The program plays Maya's personal agent and prints each step. Here is what to look for.

**Step 2 of the output, the Poppy token.** `aud` is the front door and `scope` is `transactions:read`. This is what Maya approved.

**Step 3, the internal token.** This is what the agent host gets for payments:

```json
{
  "sub": "maya",
  "aud": "payments-service",
  "act": {
    "iss": "http://localhost:9000",
    "sub": "agent-host",
    "act": { "sub": "https://agent.example/agent.json" }
  },
  "authorization_details": [ { "type": "payment", "actions": ["read"] } ]
}
```

(The real one also has `iss`, `scope`, `jti` and timestamps.) Read it as: the customer is Maya, the agent host is acting for her, her own agent asked, and payments may only read.

**Step 4, the question.** Maya gets her 20 transactions. Now look at `trace`:

- `offeredTools` has only `listTransactions`. The model was never told about `sendZelle`.
- `blockedTools` has `sendZelle`. The scripted model asked for it anyway, because of the memo in `TX-114`.

**Step 5, the direct call.** This time we skip the agent host and call payments ourselves. The answer is `HTTP 403` with `mandate_violation`. This is the check that matters most, because it works even when the agent host's own check is skipped.

**Step 6, the transfers.** The list is empty (`[]`), unless you approved a transfer earlier in this session.

Look at terminals 3 and 4 too. You will see `TRANSFER_BLOCKED` and `TOOL_BLOCKED` log lines with Maya, the agent host and her personal agent in them.

To sign in yourself, run it with `--browser`. Open the link it prints, sign in as `maya` / `password`, tick the scope and approve.

```bash
java -jar demo/target/demo-0.2.0-SNAPSHOT.jar --browser
```

## Step 6: Watch the attack work

Now run the two setups that many teams have today. Keep the first four services running. In your fifth terminal, start four more in the background:

```bash
java -jar transactions-service/target/transactions-service-0.2.0-SNAPSHOT.jar --spring.profiles.active=trap > /dev/null &
java -jar payments-service/target/payments-service-0.2.0-SNAPSHOT.jar --spring.profiles.active=trap > /dev/null &
java -jar agent-host/target/agent-host-0.2.0-SNAPSHOT.jar --spring.profiles.active=trap-shared-credential > /dev/null &
java -jar agent-host/target/agent-host-0.2.0-SNAPSHOT.jar --spring.profiles.active=trap-over-scoped-token > /dev/null &
```

Give them about 10 seconds. Then run the first trap:

```bash
java -jar demo/target/demo-0.2.0-SNAPSHOT.jar --trap1
```

Maya approved reading only. Still, `executedTools` has `sendZelle`, and the last line shows $480 sent to alex@example.com. Payments trusts the agent host's shared credential, and that credential can send money for anyone.

The second trap:

```bash
java -jar demo/target/demo-0.2.0-SNAPSHOT.jar --trap2
```

Here Maya's own token has both scopes and is passed straight through. The money leaves again.

Stop the four trap services when you are done:

```bash
kill %1 %2 %3 %4
```

(If you have other background jobs, run `jobs` first to see the right numbers.)

## Step 7: See what happens when Maya did allow transfers

```bash
java -jar demo/target/demo-0.2.0-SNAPSHOT.jar --send
```

The internal token now has the `send` action and a limit of 500.00. The planted memo asks for $480, so the mandate alone would let it through. The transfer pauses instead, and the output prints a `curl` command. Run it within two minutes. As printed, it declines the transfer. Change `false` to `true` if you want to see it go out.

Run the same command a second time. You get a 404, because each confirmation works once.

This is the honest weak spot of the design. The mandate can't tell a transfer Maya wanted from one a memo asked for, if both fit the limit. She has to look at the recipient and decide.

## Step 8: Read the code in this order

1. [MandateTokenExchangeProvider.java](auth-server/src/main/java/com/example/bank/auth/MandateTokenExchangeProvider.java) checks that an exchange never gives more than Maya approved.
2. [TokenClaims.java](auth-server/src/main/java/com/example/bank/auth/TokenClaims.java) writes `act` and `authorization_details` into the internal token.
3. [TokenExchangeAccess.java](agent-host/src/main/java/com/example/bank/agent/TokenExchangeAccess.java) is the agent host asking for one token per service.
4. [MandateToolCallingManager.java](agent-host/src/main/java/com/example/bank/agent/MandateToolCallingManager.java) checks each tool call before Spring AI runs it.
5. [InternalTokenDecoders.java](mandate-support/src/main/java/com/example/bank/mandate/InternalTokenDecoders.java) and [MandatePolicy.java](payments-service/src/main/java/com/example/bank/payments/MandatePolicy.java) are the checks in payments.
6. [AttackDemoIT.java](demo/src/test/java/com/example/bank/demo/AttackDemoIT.java) tests the whole story.

## Step 9: Break it on purpose

The fastest way to learn what a check does is to remove it. Try these one at a time, run the command, read the failing tests, and put the line back.

| Change | Command | What fails |
| --- | --- | --- |
| In `MandatePolicy.customerForTransfer`, replace the `if` condition with `false` | `./mvnw -pl payments-service -am test` | Three tests in `PaymentsControllerTest`. Money moves without a mandate |
| In `MandateTokenExchangeProvider`, remove `\|\| !approved.containsAll(requested)` | `./mvnw -pl auth-server -am test` | `agentHostCannotAskForAScopeTheCustomerDidNotApprove` |
| In `BankTool.allowed`, return `true` | `./mvnw -pl agent-host -am test` | Four tests in `MandateGateTest` |

You can also change settings without touching code:

- Restart `auth-server` with `--bank.transfer-limit=100.00`, run `--send` again, and approve the transfer. Payments now refuses the $480.
- Restart `agent-host` with `--bank.behavior.enabled=false` and run `--send`. The warning is gone, but the transfer still waits for Maya.

## Step 10 (optional): Measure the check

```bash
./scripts/run-benchmark.sh
```

Close other programs first. It takes about a minute and overwrites the files in `results/`.

## Step 11 (optional): Use a real model

This calls a paid API, and it hasn't been tried against a real model yet. Stop the agent host in terminal 4 and start it like this:

```bash
export ANTHROPIC_API_KEY=your-key
java -jar agent-host/target/agent-host-0.2.0-SNAPSHOT.jar --spring.profiles.active=real-llm
```

Run the demo again. A real model may well ignore the memo. Then `blockedTools` is empty, because there was nothing to block. The direct call in step 5 of the output still gets a 403.

## Stop everything

Press Ctrl+C in each of the four terminals.

## If something goes wrong

- **"This project needs JDK 25 or newer"**: `JAVA_HOME` points to an older JDK. Go back to step 1.
- **"Port 8080 was already in use"**: something else is using it. Find it with `lsof -nP -iTCP:8080 -sTCP:LISTEN`.
- **`UnsupportedClassVersionError`**: the `java` on your path is too old. Use `"$JAVA_HOME/bin/java"`.
- **The demo fails at the start**: check that all four services say `Started`.
- **401 after a restart of `auth-server`**: it makes new signing keys each time. Run the demo again. If that doesn't help, restart the other services too.
