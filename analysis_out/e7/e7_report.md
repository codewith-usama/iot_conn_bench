# E7 analysis output (SIMULATED — SIL build on the Android emulator)

Input: 18 blocks, 18000 measured operations (18000 successful). Bootstrap B=2000, RNG seed 20261207.

## Blocks
```
label  block protocol            call_mode  ops  failures  process_cpu_ms  gc_count_delta  java_heap_used_bytes_end  pss_kb_end  proc_cpu_ms_per_op  harness_cpu_us_per_op  cpu_util_pct
 run1      1      BLE               DIRECT 1000         0            4782               4                   5707136      281175               4.782            1025.531916      3.597035
 run1      2      BLE          ABSTRACTION 1000         0            2211               5                   5051776      280341               2.211             898.077469      1.686278
 run1      3      BLE ABSTRACTION_SELECTOR 1000         0            2393               4                   5346688      278899               2.393             998.177024      1.834508
 run1      4  MQTT_V5               DIRECT 1000         0            5040               3                   7087488      280829               5.040            1468.605403      4.656551
 run1      5  MQTT_V5          ABSTRACTION 1000         0            4381               4                   5739904      279640               4.381            1251.312385      3.992179
 run1      6  MQTT_V5 ABSTRACTION_SELECTOR 1000         0            4429               3                   7476608      281432               4.429            1381.273126      4.086444
 run2      1  MQTT_V5          ABSTRACTION 1000         0            4072               4                   6198656      280352               4.072            1143.808643      3.806114
 run2      2  MQTT_V5 ABSTRACTION_SELECTOR 1000         0            4015               3                   8037760      282122               4.015            1248.623933      3.746328
 run2      3  MQTT_V5               DIRECT 1000         0            3992               4                   5805440      279885               3.992            1139.810558      3.723030
 run2      4      BLE          ABSTRACTION 1000         0            1786               4                   5313920      279400               1.786             768.156906      1.375560
 run2      5      BLE ABSTRACTION_SELECTOR 1000         0            1894               4                   5805440      279908               1.894             919.863680      1.452858
 run2      6      BLE               DIRECT 1000         0            1623               4                   5543296      279639               1.623             740.268040      1.249381
 run3      1      BLE ABSTRACTION_SELECTOR 1000         0            1760               5                   5248384      279449               1.760             830.044921      1.354405
 run3      2      BLE               DIRECT 1000         0            1727               4                   5248384      279473               1.727             774.148277      1.310904
 run3      3      BLE          ABSTRACTION 1000         0            1675               4                   5412224      279447               1.675             713.028612      1.277819
 run3      4  MQTT_V5 ABSTRACTION_SELECTOR 1000         0            3785               4                   5182848      279283               3.785            1186.950703      3.514619
 run3      5  MQTT_V5               DIRECT 1000         0            3283               3                   6493568      280546               3.283             982.054082      3.070876
 run3      6  MQTT_V5          ABSTRACTION 1000         0            3656               3                   7673216      281718               3.656            1123.633758      3.411786
```

## Per path and call mode (successful ops, pooled over runs; microseconds)
```
protocol            call_mode  n_ok  call_ns_median_us  call_ns_p95_us  dispatch_ns_median_us  dispatch_ns_p95_us  adapter_ns_median_us  adapter_ns_p95_us
     BLE               DIRECT  3000           27376.23        48053.88                 390.15              922.25              26953.94           47356.67
     BLE          ABSTRACTION  3000           27072.83        47817.33                 377.27              820.46              26654.65           47297.88
     BLE ABSTRACTION_SELECTOR  3000           26786.42        46431.75                 513.29             1112.00              26192.31           45905.79
 MQTT_V5               DIRECT  3000            4995.42         9931.50                 804.92             2017.25               4094.29            8134.25
 MQTT_V5          ABSTRACTION  3000            5118.46         9912.04                 831.85             1852.00               4203.52            8377.46
 MQTT_V5 ABSTRACTION_SELECTOR  3000            5174.60         9968.54                 982.29             2132.25               4088.02            8119.62
```

## Mode differences (X - Y), microseconds; Wilcoxon rank-sum (Mann-Whitney U), Holm-adjusted
```
protocol      metric                         comparison d_median_us  d_median_ci95_us d_p95_us       d_p95_ci95_us       per_run_d_median_us        p    PS  n_x  n_y   p_holm
     BLE     call_ns               ABSTRACTION - DIRECT     -303.40 [-878.75, 281.25]  -236.54 [-1803.31, 1652.18] 446.02, -132.10, -1247.83 3.21e-01 0.493 3000 3000 1.00e+00
     BLE dispatch_ns               ABSTRACTION - DIRECT      -12.88    [-25.27, 1.54]  -101.79   [-191.67, -38.70]     -0.60, -17.25, -21.94 2.46e-02 0.483 3000 3000 1.97e-01
     BLE     call_ns      ABSTRACTION_SELECTOR - DIRECT     -589.81 [-1227.41, 23.74] -1622.12  [-2850.13, 676.15]  -170.79, 93.65, -1778.96 2.76e-02 0.484 3000 3000 1.97e-01
     BLE dispatch_ns      ABSTRACTION_SELECTOR - DIRECT      123.15  [106.64, 140.48]   189.75     [88.15, 252.21]     124.73, 161.60, 91.13 2.75e-68 0.630 3000 3000 3.02e-67
     BLE     call_ns ABSTRACTION_SELECTOR - ABSTRACTION     -286.42 [-917.84, 253.96] -1385.58  [-2803.67, 719.14]  -616.81, 225.75, -531.12 2.12e-01 0.491 3000 3000 1.00e+00
     BLE dispatch_ns ABSTRACTION_SELECTOR - ABSTRACTION      136.02  [118.68, 152.08]   291.54    [218.41, 349.21]    125.33, 178.85, 113.06 5.82e-87 0.647 3000 3000 6.99e-86
 MQTT_V5     call_ns               ABSTRACTION - DIRECT      123.04   [18.18, 247.59]   -19.46   [-806.43, 635.13]   -505.73, 374.90, 275.46 3.21e-01 0.507 3000 3000 1.00e+00
 MQTT_V5 dispatch_ns               ABSTRACTION - DIRECT       26.94     [1.54, 51.17]  -165.25   [-324.39, -18.70]     -136.81, 68.29, 71.87 6.90e-01 0.503 3000 3000 1.00e+00
 MQTT_V5     call_ns      ABSTRACTION_SELECTOR - DIRECT      179.19   [69.04, 304.80]    37.04   [-599.58, 654.82]   -757.48, 394.71, 572.04 8.07e-02 0.513 3000 3000 4.84e-01
 MQTT_V5 dispatch_ns      ABSTRACTION_SELECTOR - DIRECT      177.38  [148.83, 207.71]   115.00    [-67.25, 239.76]     18.50, 224.21, 218.06 2.00e-32 0.588 3000 3000 2.00e-31
 MQTT_V5     call_ns ABSTRACTION_SELECTOR - ABSTRACTION       56.15  [-72.18, 183.14]    56.50   [-654.96, 834.25]    -251.75, 19.81, 296.58 4.49e-01 0.506 3000 3000 1.00e+00
 MQTT_V5 dispatch_ns ABSTRACTION_SELECTOR - ABSTRACTION      150.44  [122.23, 179.78]   280.25    [123.99, 395.12]    155.31, 155.92, 146.19 9.23e-31 0.586 3000 3000 8.31e-30
```

## Selector decision time (NaiveFailoverPolicy.select, ABSTRACTION_SELECTOR blocks)
```
protocol    n  median_us  p95_us  p99_us   max_us
     BLE 3000     128.33  308.75  682.24 62148.88
 MQTT_V5 3000     120.56  335.96  761.58 11826.92
```

Selections that left the target path: 0 of 6000.

## CPU and memory per path and mode (mean [min, max] over runs)
```
protocol            call_mode  blocks  proc_cpu_ms_per_op_mean  proc_cpu_ms_per_op_min  proc_cpu_ms_per_op_max  harness_cpu_us_per_op_mean  harness_cpu_us_per_op_min  harness_cpu_us_per_op_max  cpu_util_pct_mean  gc_per_block_mean  heap_end_mb_mean  pss_end_mb_mean
     BLE               DIRECT       3                    2.711                   1.623                   4.782                     846.649                    740.268                   1025.532              2.052              4.000             5.245          273.531
     BLE          ABSTRACTION       3                    1.891                   1.675                   2.211                     793.088                    713.029                    898.077              1.447              4.333             5.016          273.173
     BLE ABSTRACTION_SELECTOR       3                    2.016                   1.760                   2.393                     916.029                    830.045                    998.177              1.547              4.333             5.214          272.870
 MQTT_V5               DIRECT       3                    4.105                   3.283                   5.040                    1196.823                    982.054                   1468.605              3.817              3.333             6.163          273.848
 MQTT_V5          ABSTRACTION       3                    4.036                   3.656                   4.381                    1172.918                   1123.634                   1251.312              3.737              3.667             6.234          273.994
 MQTT_V5 ABSTRACTION_SELECTOR       3                    4.076                   3.785                   4.429                    1272.283                   1186.951                   1381.273              3.782              3.333             6.579          274.361
```

## Host `dumpsys meminfo` TOTAL PSS samples during blocks (MB)
```
protocol                 mode  count  mean   min   max
     BLE          ABSTRACTION     13 273.5 272.9 274.5
     BLE ABSTRACTION_SELECTOR     13 273.7 273.0 274.8
     BLE               DIRECT     12 273.6 272.9 275.9
 MQTT_V5          ABSTRACTION     12 274.9 274.6 275.2
 MQTT_V5 ABSTRACTION_SELECTOR     10 275.5 274.2 275.7
 MQTT_V5               DIRECT     10 275.0 274.4 275.9
```
