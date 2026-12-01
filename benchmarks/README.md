# Synthetic API benchmark

Start the IntelliCart API in the default demo profile. Then run:

```sh
k6 run --summary-export=/tmp/intellicart-k6.json benchmarks/dashboard.js
```

The fixed-arrival workload sends 20 dashboard requests per second for 15 seconds. k6 uses one synthetic browser session per virtual user and reuses its cookies. The script accepts a loopback address through `INTELLICART_BENCH_URL` and tests only the IntelliCart-owned endpoint. See [measured results](../docs/testing/VERIFICATION.md).

## Signed-in dashboard

Use a disposable Compose project because fixture creation stores a synthetic account, household and plan.

```sh
OPENAI_API_KEY= INTELLICART_OPENAI_MODEL= INTELLICART_PORT=5182 INTELLICART_MAIL_PORT=8026 docker compose -p intellicart-verify up --build --wait
INTELLICART_BENCH_URL=http://127.0.0.1:5182 INTELLICART_BENCH_MAIL_URL=http://127.0.0.1:8026 k6 run --summary-export=/tmp/intellicart-private-k6.json benchmarks/private-dashboard.js
docker compose -p intellicart-verify down
```

Fixture signup verifies its email using the isolated Mailpit service before the workload starts. The same short arrival rate exercises the signed-in dashboard and checks seeded pantry state on every read. The dashboard submetrics exclude fixture setup. See [current verification](../docs/testing/LOCAL_COMPLETION_VERIFICATION.md).
