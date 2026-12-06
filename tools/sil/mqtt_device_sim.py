#!/usr/bin/env python3
"""SIL MQTT v5 device simulator: stands in for the ESP32 on the MQTT path.

Follows the proposed contract in docs/DEVICE_CONTRACT.md:
  command (phone -> device):  {"id":"<op id>","op":"WRITE_STATE"|"READ_STATE","v":<value>,"pad":"..."}
  ack     (device -> phone):  {"id":"<same op id>","st":"ok","v":<current state>}
The app's MQTT adapter is the real HiveMQ client and the broker is a real Mosquitto, so this script
is the only simulated part of the MQTT path. Impairment profiles (delay/loss/outage) are applied in
the app (SilMqttWrapper) so all three paths share one definition; the flags below exist only to
test the app's correlation and validation logic (E0 fault-injection checks F05-F07).

Usage:
  python3 tools/sil/mqtt_device_sim.py --host 127.0.0.1 --cmd-topic thesis/sil/cmd --ack-topic thesis/sil/ack
"""
import argparse, csv, json, random, signal, sys, time
import paho.mqtt.client as mqtt
from paho.mqtt.properties import Properties
from paho.mqtt.packettypes import PacketTypes

ap = argparse.ArgumentParser()
ap.add_argument("--host", default="127.0.0.1")
ap.add_argument("--port", type=int, default=1883)
ap.add_argument("--cmd-topic", default="thesis/sil/cmd")
ap.add_argument("--ack-topic", default="thesis/sil/ack")
ap.add_argument("--state-topic", default="thesis/sil/state")
ap.add_argument("--qos", type=int, default=1)
ap.add_argument("--client-id", default="sil-device-sim")
ap.add_argument("--seed", type=int, default=42)
ap.add_argument("--dup-ack-prob", type=float, default=0.0, help="F05: send the ack twice")
ap.add_argument("--wrong-id-prob", type=float, default=0.0, help="F06: ack with a different op id")
ap.add_argument("--wrong-state-prob", type=float, default=0.0, help="F07: ack with the wrong state value")
ap.add_argument("--log", default="sil_device_log.csv", help="device-side event log (host monotonic clock)")
a = ap.parse_args()

rnd = random.Random(a.seed)
state = {"v": 0}
log_f = open(a.log, "a", newline="")
log = csv.writer(log_f)
if log_f.tell() == 0:
    log.writerow(["host_mono_ns", "event", "op_id", "op", "value_in", "value_out", "fault"])

def on_connect(c, userdata, flags, reason_code, properties):
    print(f"connected: reason={reason_code} protocol=MQTTv5", flush=True)
    c.subscribe(a.cmd_topic, qos=a.qos)

def on_message(c, userdata, msg):
    t = time.monotonic_ns()
    try:
        cmd = json.loads(msg.payload.decode())
    except Exception as e:
        log.writerow([t, "bad_json", "", "", "", "", str(e)]); return
    op_id, op = cmd.get("id"), cmd.get("op")
    if op == "WRITE_STATE" and "v" in cmd:
        state["v"] = int(cmd["v"])
    fault = ""
    out_id, out_v = op_id, state["v"]
    if rnd.random() < a.wrong_id_prob:
        out_id, fault = f"{op_id}-WRONG", "wrong_id"
    if rnd.random() < a.wrong_state_prob:
        out_v, fault = 1 - state["v"], (fault + "+wrong_state").strip("+")
    ack = json.dumps({"id": out_id, "st": "ok", "v": out_v})
    props = Properties(PacketTypes.PUBLISH)
    if msg.properties is not None and getattr(msg.properties, "CorrelationData", None):
        props.CorrelationData = msg.properties.CorrelationData
    topic = a.ack_topic
    if msg.properties is not None and getattr(msg.properties, "ResponseTopic", None):
        topic = msg.properties.ResponseTopic
    c.publish(topic, ack, qos=a.qos, properties=props)
    if rnd.random() < a.dup_ack_prob:
        c.publish(topic, ack, qos=a.qos, properties=props); fault = (fault + "+dup_ack").strip("+")
    if op == "WRITE_STATE":
        c.publish(a.state_topic, json.dumps({"v": state["v"]}), qos=a.qos)
    log.writerow([t, "cmd", op_id, op, cmd.get("v", ""), out_v, fault])
    log_f.flush()

c = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=a.client_id, protocol=mqtt.MQTTv5)
c.on_connect = on_connect
c.on_message = on_message
c.connect(a.host, a.port, keepalive=60)
signal.signal(signal.SIGINT, lambda *_: (c.disconnect(), log_f.close(), sys.exit(0)))
print(f"SIL device simulator on {a.host}:{a.port} cmd={a.cmd_topic} ack={a.ack_topic} (Ctrl-C to stop)", flush=True)
c.loop_forever()
