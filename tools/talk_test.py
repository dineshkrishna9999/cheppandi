"""Talks to Gemini Live in Telugu with recorded sentences, without playing any sound.

Usage: python talk_test.py <key file> [model]
Checks the prompt, the chosen tool and the reply delay before the app is tried on a TV.
"""
import asyncio
import base64
import json
import subprocess
import sys
import tempfile
import time
from pathlib import Path

import websockets

URL = ("wss://generativelanguage.googleapis.com/ws/"
       "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
RATE = 16000
CHUNK_SECONDS = 0.1
VOICE = "Kore"
PROMPT = Path(__file__).parent.parent / "src/main/assets/prompt.txt"
TOOLS = Path(__file__).parent.parent / "src/main/assets/tools.json"
MOVIES = ["1: They Call Him OG", "2: Summer Holidays", "3: G.O.A.T", "4: Cosmic Samson"]

TALKS = {
    "yes, then OG": ["అవును, పెట్టు", "ఓజీ పెట్టు"],
    "OG at once": ["ఓజీ సినిమా పెట్టు"],
    "which ones?": ["ఏం సినిమాలు ఉన్నాయి?", "రెండోది పెట్టు"],
    "no, songs": ["వద్దు", "అవును, పాత ఘంటసాల పాటలు పెట్టు"],
    "missing movie": ["బాహుబలి పెట్టు"],
    "stop": ["ఏమీ వద్దు, ఆపేయ్"],
}


def speech(text):
    with tempfile.NamedTemporaryFile(suffix=".wav") as f:
        subprocess.run(["say", "-v", "Geeta", "-o", f.name, f"--data-format=LEI16@{RATE}", text], check=True)
        data = Path(f.name).read_bytes()
    return data[data.index(b"data") + 8:]


async def send_audio(ws, pcm):
    step = int(RATE * CHUNK_SECONDS) * 2
    for i in range(0, len(pcm), step):
        blob = {"data": base64.b64encode(pcm[i:i + step]).decode(), "mimeType": f"audio/pcm;rate={RATE}"}
        await ws.send(json.dumps({"realtimeInput": {"audio": blob}}))
        await asyncio.sleep(CHUNK_SECONDS)


async def turn(ws, pcm):
    """Says one sentence, then keeps sending silence as a real mic would. Returns what came back."""
    silence = bytes(int(RATE * CHUNK_SECONDS) * 2)
    said_at = None

    async def talk():
        nonlocal said_at
        await send_audio(ws, pcm)
        said_at = time.time()
        while True:
            await send_audio(ws, silence)

    talker = asyncio.create_task(talk())
    heard, reply, calls, delay = "", "", [], None
    try:
        async for raw in ws:
            msg = json.loads(raw)
            content = msg.get("serverContent", {})
            heard += content.get("inputTranscription", {}).get("text", "")
            reply += content.get("outputTranscription", {}).get("text", "")
            if any("inlineData" in p for p in content.get("modelTurn", {}).get("parts", [])) and delay is None and said_at:
                delay = time.time() - said_at
            for call in msg.get("toolCall", {}).get("functionCalls", []):
                calls.append(f"{call['name']}({json.dumps(call.get('args', {}), ensure_ascii=False)})")
                if delay is None and said_at:
                    delay = time.time() - said_at
                await ws.send(json.dumps({"toolResponse": {"functionResponses": [
                    {"id": call["id"], "name": call["name"], "response": {"result": "ok"}}]}}))
            if content.get("turnComplete"):
                break
    finally:
        talker.cancel()
    return heard.strip(), reply.strip(), calls, delay


async def main():
    key = Path(sys.argv[1]).read_text().strip()
    model = sys.argv[2] if len(sys.argv) > 2 else "gemini-4-live"
    setup = {"setup": {
        "model": f"models/{model}",
        "generationConfig": {
            "responseModalities": ["AUDIO"],
            "speechConfig": {"languageCode": "te-IN", "voiceConfig": {"prebuiltVoiceConfig": {"voiceName": VOICE}}},
            "thinkingConfig": {"thinkingLevel": "MINIMAL"},
        },
        "systemInstruction": {"parts": [{"text": PROMPT.read_text().replace("{movies}", "\n".join(MOVIES))}]},
        "tools": [{"functionDeclarations": json.loads(TOOLS.read_text())}],
        "inputAudioTranscription": {}, "outputAudioTranscription": {},
        "realtimeInputConfig": {"automaticActivityDetection": {"silenceDurationMs": 500}},
    }}
    for name, lines in TALKS.items():
        start = time.time()
        async with websockets.connect(URL, additional_headers={"x-goog-api-key": key}, max_size=None) as ws:
            await ws.send(json.dumps(setup))
            json.loads(await asyncio.wait_for(ws.recv(), 15))
            print(f"\n### {name}  (connected in {time.time() - start:.1f}s)")
            for line in lines:
                heard, reply, calls, delay = await asyncio.wait_for(turn(ws, speech(line)), 40)
                print(f"  parent: {line}\n   heard: {heard}\n      TV: {reply}")
                print(f"   tools: {calls}   reply after {delay if delay is None else round(delay, 2)}s")


asyncio.run(main())
