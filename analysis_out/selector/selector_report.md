# Offline selector evaluation

Execution modes: SIMULATED. Paths: BLE, MQTT_V5, MATTER. Rounds: 1440. Failure cost: 1113 ms. Learned models scored leave-one-condition-out.

**trained on SIL data: reflects injected profiles, not radio behaviour.** Use as a pipeline demonstration only.

```
                    cond         policy  rounds  success_rate  mean_cost_ms  median_cost_ms  regret_ms  switches
            sil_baseline      FIXED_BLE     180         1.000        30.029          24.882     21.748         0
            sil_baseline  FIXED_MQTT_V5     180         1.000        13.798           2.190      5.516         0
            sil_baseline   FIXED_MATTER     180         1.000        48.869          44.960     40.587         0
            sil_baseline NAIVE_FAILOVER     180         1.000        30.029          24.882     21.748         0
            sil_baseline          RULES     180         1.000        13.821           2.295      5.539        11
            sil_baseline           TREE     180         1.000        13.798           2.190      5.516         0
            sil_baseline         LOGREG     180         1.000        13.798           2.190      5.516         0
            sil_baseline         ORACLE     180         1.000         8.282           2.190      0.000        31
               sil_delay      FIXED_BLE     180         1.000       126.211         125.342     20.471         0
               sil_delay  FIXED_MQTT_V5     180         1.000       111.191         109.414      5.450         0
               sil_delay   FIXED_MATTER     180         1.000       149.437         144.970     43.697         0
               sil_delay NAIVE_FAILOVER     180         1.000       126.211         125.342     20.471         0
               sil_delay          RULES     180         1.000       113.413         110.721      7.672        19
               sil_delay           TREE     180         1.000       115.019         114.584      9.278        40
               sil_delay         LOGREG     180         1.000       111.191         109.414      5.450         0
               sil_delay         ORACLE     180         1.000       105.741         105.369      0.000        75
                sil_loss      FIXED_BLE     180         0.900       135.757          26.558    127.638         0
                sil_loss  FIXED_MQTT_V5     180         0.900       118.697           2.808    110.579         0
                sil_loss   FIXED_MATTER     180         0.833       227.435          53.428    219.317         0
                sil_loss NAIVE_FAILOVER     180         0.883       145.712          17.406    137.594        23
                sil_loss          RULES     180         0.900       124.188           4.533    116.070        29
                sil_loss           TREE     180         0.883       139.216           3.355    131.098        54
                sil_loss         LOGREG     180         0.883       138.891           3.218    130.772        48
                sil_loss         ORACLE     180         1.000         8.118           2.808      0.000        39
          sil_outage_ble      FIXED_BLE     180         0.783       261.844          28.487    257.830         0
          sil_outage_ble  FIXED_MQTT_V5     180         1.000         4.013           2.527      0.000         0
          sil_outage_ble   FIXED_MATTER     180         1.000        48.832          47.637     44.819         0
          sil_outage_ble NAIVE_FAILOVER     180         0.983        23.739           2.692     19.726         5
          sil_outage_ble          RULES     180         1.000         4.219           2.606      0.206         5
          sil_outage_ble           TREE     180         1.000         4.790           2.586      0.777         6
          sil_outage_ble         LOGREG     180         1.000         4.013           2.527      0.000         0
          sil_outage_ble         ORACLE     180         1.000         4.013           2.527      0.000         0
         sil_outage_wifi      FIXED_BLE     180         1.000        30.232          27.021     16.635         0
         sil_outage_wifi  FIXED_MQTT_V5     180         0.767       270.674           4.490    257.077         0
         sil_outage_wifi   FIXED_MATTER     180         0.783       282.295          49.835    268.697         0
         sil_outage_wifi NAIVE_FAILOVER     180         1.000        30.232          27.021     16.635         0
         sil_outage_wifi          RULES     180         0.983        40.129           6.862     26.532        18
         sil_outage_wifi           TREE     180         0.917       109.423           4.490     95.826         6
         sil_outage_wifi         LOGREG     180         0.950        73.768           4.490     60.170         6
         sil_outage_wifi         ORACLE     180         1.000        13.597           4.490      0.000        27
    sil_scen_alternating      FIXED_BLE     180         0.767       280.242          29.969    269.419         0
    sil_scen_alternating  FIXED_MQTT_V5     180         0.783       248.994           2.551    238.170         0
    sil_scen_alternating   FIXED_MATTER     180         0.767       293.844          50.485    283.021         0
    sil_scen_alternating NAIVE_FAILOVER     180         0.950        75.809          17.536     64.986         9
    sil_scen_alternating          RULES     180         0.967        50.529           3.216     39.706        14
    sil_scen_alternating           TREE     180         0.967        47.639           2.574     36.816        14
    sil_scen_alternating         LOGREG     180         0.950        67.362           2.551     56.538         6
    sil_scen_alternating         ORACLE     180         1.000        10.823           2.551      0.000        12
    sil_scen_ble_degrade      FIXED_BLE     180         0.867       291.442         181.611    279.569         0
    sil_scen_ble_degrade  FIXED_MQTT_V5     180         1.000        19.849           2.559      7.976         0
    sil_scen_ble_degrade   FIXED_MATTER     180         1.000        54.704          51.278     42.831         0
    sil_scen_ble_degrade NAIVE_FAILOVER     180         0.983        38.798           3.224     26.926         5
    sil_scen_ble_degrade          RULES     180         0.994        25.382           2.761     13.510        14
    sil_scen_ble_degrade           TREE     180         1.000        19.444           2.559      7.572         4
    sil_scen_ble_degrade         LOGREG     180         1.000        19.849           2.559      7.976         0
    sil_scen_ble_degrade         ORACLE     180         1.000        11.873           2.559      0.000        24
sil_scen_wifi_congestion      FIXED_BLE     180         1.000        25.930          23.307     10.192         0
sil_scen_wifi_congestion  FIXED_MQTT_V5     180         0.933       179.857         169.509    164.119         0
sil_scen_wifi_congestion   FIXED_MATTER     180         0.950       204.256         199.795    188.518         0
sil_scen_wifi_congestion NAIVE_FAILOVER     180         1.000        25.930          23.307     10.192         0
sil_scen_wifi_congestion          RULES     180         1.000        28.066          20.104     12.328        11
sil_scen_wifi_congestion           TREE     180         0.933       179.857         169.509    164.119         0
sil_scen_wifi_congestion         LOGREG     180         0.933       165.757          34.855    150.019        30
sil_scen_wifi_congestion         ORACLE     180         1.000        15.738          16.351      0.000         8
                     ALL      FIXED_BLE    1440         0.915       147.711          31.296    125.438         0
                     ALL  FIXED_MQTT_V5    1440         0.923       120.884           3.337     98.611         0
                     ALL   FIXED_MATTER    1440         0.917       163.709          55.304    141.436         0
                     ALL NAIVE_FAILOVER    1440         0.975        62.058          22.547     39.785        44
                     ALL          RULES    1440         0.981        49.968           4.966     27.695       128
                     ALL           TREE    1440         0.962        78.648           3.658     56.375       124
                     ALL         LOGREG    1440         0.965        74.329           3.553     52.055        90
                     ALL         ORACLE    1440         1.000        22.273           3.337      0.000       216
```

## Frozen decision tree (all data)

```
|--- f_med_MATTER <= 191.65
|   |--- f_med_MQTT_V5 <= 6.64
|   |   |--- f_last_ok_MQTT_V5 <= 0.50
|   |   |   |--- class: BLE
|   |   |--- f_last_ok_MQTT_V5 >  0.50
|   |   |   |--- class: MQTT_V5
|   |--- f_med_MQTT_V5 >  6.64
|   |   |--- f_med_BLE <= 192.74
|   |   |   |--- class: MQTT_V5
|   |   |--- f_med_BLE >  192.74
|   |   |   |--- class: MATTER
|--- f_med_MATTER >  191.65
|   |--- f_med_BLE <= 583.74
|   |   |--- f_med_MQTT_V5 <= 183.57
|   |   |   |--- class: BLE
|   |   |--- f_med_MQTT_V5 >  183.57
|   |   |   |--- class: BLE
|   |--- f_med_BLE >  583.74
|   |   |--- class: MQTT_V5
```
