# Online selector analysis output (SIMULATED)

Model tree-b4faa1f35439 (trained on sil_baseline, sil_delay, sil_loss, sil_outage_ble, sil_outage_wifi, sil_scen_alternating, sil_scen_ble_degrade, sil_scen_wifi_congestion; execution modes SIMULATED). Failure cost 1031.5 ms.

## Decision audit (online MODEL_BASED_SELECTOR runs, warm-up + measured)

```
{
  "runs": 12,
  "ops": 2520,
  "decisions": 2520,
  "version_ok": 2520,
  "feature_ok": 2520,
  "predict_ok": 2520,
  "path_ok": 2520,
  "fallbacks": 0,
  "max_abs_feature_diff": 0.0
}
```

## Per run (measured ops)
```
                    cond                               run_id  seed   n  succ    cost    p50     p95  switches  share_BLE  share_MQTT_V5  share_MATTER  fallbacks            selection
            sil_baseline 3b1183d6-e8ac-4945-882c-69bfd44576cf     3 200 1.000   3.380  1.711  10.397         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
            sil_baseline 8e36bad0-ece4-4065-a9c4-ad7fd953c071     2 200 1.000   2.641  1.734   6.456         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
            sil_baseline bc976c94-428f-4f80-84ca-a279f6262d71     1 200 1.000  53.974 37.069 154.309         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_alternating 0be6ce25-fc81-4493-900e-ad429d4d99f1     1 200 0.800 208.677  1.792   8.145         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_alternating 5f21465a-d535-4034-9704-f60236a72e06     3 200 0.800 208.088  1.590   4.452         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_alternating c67f37a1-ca0d-41b7-8702-dcff265cb16f     2 200 0.800 209.446  1.804   9.747         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_ble_degrade 0d13bc69-568a-4fd0-9dfd-1e3427646f07     2 200 1.000   2.599  1.637   7.279         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_ble_degrade 4a241739-a5af-4f27-8653-4f25b8bd37a6     3 200 1.000   4.835  1.965  16.728         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
    sil_scen_ble_degrade 4e15fe31-0bae-406f-a8d2-da82be61a4f3     1 200 1.000  28.080  8.903  87.020         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
sil_scen_wifi_congestion 6650a690-d917-4a38-b3ad-e3e8c4bd7c1f     2 200 0.955 146.184 81.402 241.229         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
sil_scen_wifi_congestion 9d14d269-d831-4f90-926c-ad9a795f7da3     3 200 0.935 157.239  8.500 246.138         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
sil_scen_wifi_congestion bdb62266-e7cb-4287-bbd5-a437db1e277a     1 200 0.960 138.977 10.567 246.615         0      0.000          1.000         0.000          0 MODEL_BASED_SELECTOR
            sil_baseline 26f72f74-b5ae-4fd1-a630-3d837d64232f     1 200 1.000  28.446 25.310  63.596         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
            sil_baseline 34089e23-93c1-48db-93ab-85b813f35f92     3 200 1.000  30.785 27.972  65.666         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
            sil_baseline d7d278cf-08ba-4f50-ab2d-dbe666a42c08     2 200 1.000  33.172 27.774  68.146         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
    sil_scen_alternating 1bf59bce-77dc-483d-ae6b-90dcba942adf     2 200 0.985  34.659 18.978  64.182         3      0.595          0.400         0.005          0       NAIVE_FAILOVER
    sil_scen_alternating b4af8709-85b9-4362-a5d3-e3ea1bc23aa9     1 200 0.985  34.538 18.785  62.293         3      0.595          0.400         0.005          0       NAIVE_FAILOVER
    sil_scen_alternating b754381e-763e-40a4-ace6-7a642df1814c     3 200 0.985  34.386 19.279  62.344         3      0.595          0.400         0.005          0       NAIVE_FAILOVER
    sil_scen_ble_degrade 1ea8d8db-333a-4b01-92cd-0766237cba84     1 200 0.995  16.971  2.614  39.838         1      0.220          0.780         0.000          0       NAIVE_FAILOVER
    sil_scen_ble_degrade 5107d7f0-0485-445c-87fa-f7bfee3bed9d     2 200 0.995  21.116  2.797  63.541         1      0.245          0.755         0.000          0       NAIVE_FAILOVER
    sil_scen_ble_degrade 8683f8ee-90c4-406f-997d-039d44c48a0f     3 200 0.995  13.155  2.556  33.780         1      0.205          0.795         0.000          0       NAIVE_FAILOVER
sil_scen_wifi_congestion 479c0353-9435-481d-ac65-16d4ca3d1acf     1 200 1.000  29.994 25.866  64.215         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
sil_scen_wifi_congestion 74f040d4-0f3b-4956-b867-04f3e737e337     2 200 1.000  31.775 26.767  66.223         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
sil_scen_wifi_congestion 9b5718b5-b1e3-4767-8edf-52c87e24651f     3 200 1.000  29.633 25.515  64.631         0      1.000          0.000         0.000          0       NAIVE_FAILOVER
```

## Per profile: online (mean [min–max] over runs) vs offline replay

| Profile | Policy | Runs | Success | Mean cost ms | p50 ms | P95 ms | Switches / run | Path share BLE / MQTT / MATTER | Fallbacks |
|---|---|---|---|---|---|---|---|---|---|
| `sil_baseline` | online MODEL_BASED_SELECTOR | 3 | 1.000 [1.000–1.000] | 20.0 [2.6–54.0] | 13.5 [1.7–37.1] | 57.1 [6.5–154.3] | 0.0 [0.0–0.0] | 0.00 / 1.00 / 0.00 | 0 |
| `sil_baseline` | online NAIVE_FAILOVER | 3 | 1.000 [1.000–1.000] | 30.8 [28.4–33.2] | 27.0 [25.3–28.0] | 65.8 [63.6–68.1] | 0.0 [0.0–0.0] | 1.00 / 0.00 / 0.00 | 0 |
| `sil_baseline` | offline FROZEN_TREE (in-sample) | 3 × 60 rounds | 1.000 | 4.0 | – | – | 0.0 | – | – |
| `sil_baseline` | offline TREE (LOCO) | 3 × 60 rounds | 1.000 | 4.0 | – | – | 0.0 | – | – |
| `sil_baseline` | offline NAIVE_FAILOVER | 3 × 60 rounds | 1.000 | 27.6 | – | – | 0.0 | – | – |
| `sil_baseline` | offline FIXED_MQTT_V5 | 3 × 60 rounds | 1.000 | 4.0 | – | – | 0.0 | – | – |
| `sil_baseline` | offline ORACLE | 3 × 60 rounds | 1.000 | 3.4 | – | – | 1.7 | – | – |
| `sil_scen_alternating` | online MODEL_BASED_SELECTOR | 3 | 0.800 [0.800–0.800] | 208.7 [208.1–209.4] | 1.7 [1.6–1.8] | 7.4 [4.5–9.7] | 0.0 [0.0–0.0] | 0.00 / 1.00 / 0.00 | 0 |
| `sil_scen_alternating` | online NAIVE_FAILOVER | 3 | 0.985 [0.985–0.985] | 34.5 [34.4–34.7] | 19.0 [18.8–19.3] | 62.9 [62.3–64.2] | 3.0 [3.0–3.0] | 0.59 / 0.40 / 0.01 | 0 |
| `sil_scen_alternating` | offline FROZEN_TREE (in-sample) | 3 × 60 rounds | 0.983 | 25.4 | – | – | 2.0 | – | – |
| `sil_scen_alternating` | offline TREE (LOCO) | 3 × 60 rounds | 0.983 | 25.4 | – | – | 2.0 | – | – |
| `sil_scen_alternating` | offline NAIVE_FAILOVER | 3 × 60 rounds | 0.950 | 67.6 | – | – | 3.0 | – | – |
| `sil_scen_alternating` | offline FIXED_MQTT_V5 | 3 × 60 rounds | 0.783 | 225.8 | – | – | 0.0 | – | – |
| `sil_scen_alternating` | offline ORACLE | 3 × 60 rounds | 1.000 | 8.3 | – | – | 2.0 | – | – |
| `sil_scen_ble_degrade` | online MODEL_BASED_SELECTOR | 3 | 1.000 [1.000–1.000] | 11.8 [2.6–28.1] | 4.2 [1.6–8.9] | 37.0 [7.3–87.0] | 0.0 [0.0–0.0] | 0.00 / 1.00 / 0.00 | 0 |
| `sil_scen_ble_degrade` | online NAIVE_FAILOVER | 3 | 0.995 [0.995–0.995] | 17.1 [13.2–21.1] | 2.7 [2.6–2.8] | 45.7 [33.8–63.5] | 1.0 [1.0–1.0] | 0.22 / 0.78 / 0.00 | 0 |
| `sil_scen_ble_degrade` | offline FROZEN_TREE (in-sample) | 3 × 60 rounds | 1.000 | 2.7 | – | – | 0.0 | – | – |
| `sil_scen_ble_degrade` | offline TREE (LOCO) | 3 × 60 rounds | 1.000 | 2.7 | – | – | 0.0 | – | – |
| `sil_scen_ble_degrade` | offline NAIVE_FAILOVER | 3 × 60 rounds | 0.983 | 35.4 | – | – | 1.7 | – | – |
| `sil_scen_ble_degrade` | offline FIXED_MQTT_V5 | 3 × 60 rounds | 1.000 | 2.7 | – | – | 0.0 | – | – |
| `sil_scen_ble_degrade` | offline ORACLE | 3 × 60 rounds | 1.000 | 2.7 | – | – | 0.0 | – | – |
| `sil_scen_wifi_congestion` | online MODEL_BASED_SELECTOR | 3 | 0.950 [0.935–0.960] | 147.5 [139.0–157.2] | 33.5 [8.5–81.4] | 244.7 [241.2–246.6] | 0.0 [0.0–0.0] | 0.00 / 1.00 / 0.00 | 0 |
| `sil_scen_wifi_congestion` | online NAIVE_FAILOVER | 3 | 1.000 [1.000–1.000] | 30.5 [29.6–31.8] | 26.0 [25.5–26.8] | 65.0 [64.2–66.2] | 0.0 [0.0–0.0] | 1.00 / 0.00 / 0.00 | 0 |
| `sil_scen_wifi_congestion` | offline FROZEN_TREE (in-sample) | 3 × 60 rounds | 0.994 | 32.7 | – | – | 2.7 | – | – |
| `sil_scen_wifi_congestion` | offline TREE (LOCO) | 3 × 60 rounds | 0.928 | 179.4 | – | – | 0.0 | – | – |
| `sil_scen_wifi_congestion` | offline NAIVE_FAILOVER | 3 × 60 rounds | 1.000 | 27.4 | – | – | 0.0 | – | – |
| `sil_scen_wifi_congestion` | offline FIXED_MQTT_V5 | 3 × 60 rounds | 0.928 | 179.4 | – | – | 0.0 | – | – |
| `sil_scen_wifi_congestion` | offline ORACLE | 3 × 60 rounds | 1.000 | 16.3 | – | – | 2.3 | – | – |

## Online model − online naive failover, paired by seed (mean cost ms; success)

| Profile | Δ mean cost per seed (1, 2, 3) | Δ success per seed |
|---|---|---|
| `sil_baseline` | +25.5, -30.5, -27.4 | +0.000, +0.000, +0.000 |
| `sil_scen_alternating` | +174.1, +174.8, +173.7 | -0.185, -0.185, -0.185 |
| `sil_scen_ble_degrade` | +11.1, -18.5, -8.3 | +0.005, +0.005, +0.005 |
| `sil_scen_wifi_congestion` | +109.0, +114.4, +127.6 | -0.040, -0.045, -0.065 |