# Offline selector evaluation

Execution modes: SIMULATED. Paths: BLE, MQTT_V5, MATTER. Rounds: 1440. Failure cost: 1032 ms. Learned models scored leave-one-condition-out.

**trained on SIL data: reflects injected profiles, not radio behaviour.** Use as a pipeline demonstration only.

```
                    cond         policy  rounds  success_rate  mean_cost_ms  median_cost_ms  regret_ms  switches
            sil_baseline      FIXED_BLE     180         1.000        27.606          25.442     24.238         0
            sil_baseline  FIXED_MQTT_V5     180         1.000         3.950           2.493      0.582         0
            sil_baseline   FIXED_MATTER     180         1.000        51.010          45.891     47.642         0
            sil_baseline NAIVE_FAILOVER     180         1.000        27.606          25.442     24.238         0
            sil_baseline          RULES     180         1.000         4.333           2.504      0.965         5
            sil_baseline           TREE     180         1.000         3.950           2.493      0.582         0
            sil_baseline         LOGREG     180         1.000         3.950           2.493      0.582         0
            sil_baseline         ORACLE     180         1.000         3.368           2.493      0.000         5
               sil_delay      FIXED_BLE     180         1.000       128.318         128.881     24.413         0
               sil_delay  FIXED_MQTT_V5     180         1.000       105.466         106.113      1.560         0
               sil_delay   FIXED_MATTER     180         1.000       151.769         149.695     47.863         0
               sil_delay NAIVE_FAILOVER     180         1.000       128.318         128.881     24.413         0
               sil_delay          RULES     180         1.000       107.188         107.709      3.282        13
               sil_delay           TREE     180         1.000       127.769         127.663     23.863         5
               sil_delay         LOGREG     180         1.000       105.466         106.113      1.560         0
               sil_delay         ORACLE     180         1.000       103.906         104.399      0.000        57
                sil_loss      FIXED_BLE     180         0.900       128.620          28.576    123.004         0
                sil_loss  FIXED_MQTT_V5     180         0.917        88.822           2.617     83.206         0
                sil_loss   FIXED_MATTER     180         0.867       179.632          49.534    174.016         0
                sil_loss NAIVE_FAILOVER     180         0.867       153.326          20.576    147.711        25
                sil_loss          RULES     180         0.894       119.300           3.122    113.684        26
                sil_loss           TREE     180         0.906       103.315           2.727     97.700        44
                sil_loss         LOGREG     180         0.906       102.646           2.720     97.031        38
                sil_loss         ORACLE     180         1.000         5.616           2.617      0.000        28
          sil_outage_ble      FIXED_BLE     180         0.783       245.378          29.441    242.556         0
          sil_outage_ble  FIXED_MQTT_V5     180         1.000         2.859           2.314      0.038         0
          sil_outage_ble   FIXED_MATTER     180         1.000        52.252          49.019     49.430         0
          sil_outage_ble NAIVE_FAILOVER     180         0.983        22.008           2.382     19.187         5
          sil_outage_ble          RULES     180         1.000         3.420           2.329      0.599         5
          sil_outage_ble           TREE     180         1.000         2.859           2.314      0.038         0
          sil_outage_ble         LOGREG     180         1.000         2.859           2.314      0.038         0
          sil_outage_ble         ORACLE     180         1.000         2.822           2.314      0.000         2
         sil_outage_wifi      FIXED_BLE     180         1.000        27.525          26.388     19.153         0
         sil_outage_wifi  FIXED_MQTT_V5     180         0.767       242.653           2.563    234.281         0
         sil_outage_wifi   FIXED_MATTER     180         0.783       262.979          53.939    254.606         0
         sil_outage_wifi NAIVE_FAILOVER     180         1.000        27.525          26.388     19.153         0
         sil_outage_wifi          RULES     180         0.983        27.245           2.708     18.873        11
         sil_outage_wifi           TREE     180         0.917        91.897           2.563     83.524         6
         sil_outage_wifi         LOGREG     180         0.917        92.217           2.563     83.845         6
         sil_outage_wifi         ORACLE     180         1.000         8.372           2.563      0.000         7
    sil_scen_alternating      FIXED_BLE     180         0.767       262.118          30.388    253.799         0
    sil_scen_alternating  FIXED_MQTT_V5     180         0.783       225.780           2.560    217.461         0
    sil_scen_alternating   FIXED_MATTER     180         0.767       277.497          51.493    269.179         0
    sil_scen_alternating NAIVE_FAILOVER     180         0.950        67.618          17.754     59.300         9
    sil_scen_alternating          RULES     180         0.967        44.804           2.796     36.485        11
    sil_scen_alternating           TREE     180         0.983        25.404           2.560     17.085         6
    sil_scen_alternating         LOGREG     180         0.978        31.033           2.560     22.714         6
    sil_scen_alternating         ORACLE     180         1.000         8.318           2.560      0.000         6
    sil_scen_ble_degrade      FIXED_BLE     180         0.822       318.667         195.676    316.008         0
    sil_scen_ble_degrade  FIXED_MQTT_V5     180         1.000         2.659           2.366      0.000         0
    sil_scen_ble_degrade   FIXED_MATTER     180         1.000        47.357          43.672     44.697         0
    sil_scen_ble_degrade NAIVE_FAILOVER     180         0.983        35.402           2.522     32.742         5
    sil_scen_ble_degrade          RULES     180         1.000         3.012           2.375      0.352         5
    sil_scen_ble_degrade           TREE     180         1.000         2.659           2.366      0.000         0
    sil_scen_ble_degrade         LOGREG     180         1.000         2.659           2.366      0.000         0
    sil_scen_ble_degrade         ORACLE     180         1.000         2.659           2.366      0.000         0
sil_scen_wifi_congestion      FIXED_BLE     180         1.000        27.439          26.324     11.188         0
sil_scen_wifi_congestion  FIXED_MQTT_V5     180         0.928       179.420         171.569    163.169         0
sil_scen_wifi_congestion   FIXED_MATTER     180         0.950       199.415         205.261    183.164         0
sil_scen_wifi_congestion NAIVE_FAILOVER     180         1.000        27.439          26.324     11.188         0
sil_scen_wifi_congestion          RULES     180         1.000        27.307          20.952     11.055        11
sil_scen_wifi_congestion           TREE     180         0.928       179.420         171.569    163.169         0
sil_scen_wifi_congestion         LOGREG     180         0.928       177.771         169.287    161.520         6
sil_scen_wifi_congestion         ORACLE     180         1.000        16.251          16.168      0.000         7
                     ALL      FIXED_BLE    1440         0.909       145.709          32.443    126.795         0
                     ALL  FIXED_MQTT_V5    1440         0.924       106.451           2.668     87.537         0
                     ALL   FIXED_MATTER    1440         0.921       152.739          55.683    133.825         0
                     ALL NAIVE_FAILOVER    1440         0.973        61.155          22.861     42.241        46
                     ALL          RULES    1440         0.981        42.076           2.828     23.162        93
                     ALL           TREE    1440         0.967        67.159           2.686     48.245        62
                     ALL         LOGREG    1440         0.966        64.825           2.683     45.911        56
                     ALL         ORACLE    1440         1.000        18.914           2.668      0.000       112
```

## Frozen decision tree (all data)

```
|--- f_med_MATTER <= 209.82
|   |--- f_last_ok_MATTER <= 0.50
|   |   |--- f_last_ok_MQTT_V5 <= 0.50
|   |   |   |--- class: BLE
|   |   |--- f_last_ok_MQTT_V5 >  0.50
|   |   |   |--- class: MQTT_V5
|   |--- f_last_ok_MATTER >  0.50
|   |   |--- f_med_MATTER <= 140.99
|   |   |   |--- class: MQTT_V5
|   |   |--- f_med_MATTER >  140.99
|   |   |   |--- class: MQTT_V5
|--- f_med_MATTER >  209.82
|   |--- f_last_ok_BLE <= 0.50
|   |   |--- class: MQTT_V5
|   |--- f_last_ok_BLE >  0.50
|   |   |--- f_med_MATTER <= 219.60
|   |   |   |--- class: BLE
|   |   |--- f_med_MATTER >  219.60
|   |   |   |--- class: BLE
```
