"""Records the sentences that the TV has to say without waiting for the internet, in the app's own voice.

Usage: python make_clips.py <key file>
Reads the texts from strings.xml and the voice from config.xml. Writes res/raw/<name>.pcm (24 kHz mono).
"""
import asyncio
import base64
import json
import re
import sys
import xml.etree.ElementTree as ET
from array import array
from pathlib import Path

import websockets

URL = ("wss://generativelanguage.googleapis.com/ws/"
       "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
RES = Path(__file__).parent.parent / "src/main/res"
CLIPS = ["greeting", "offline"]
RATE = 24000
QUIET = 300
EDGE = RATE // 20
TRIES = 6
PROMPT = ("You are a recording studio voice. You never answer or react to a line, you only read it. Say exactly the Telugu sentence you are given, warmly and "
          "clearly, like a friendly person at home. Say nothing before it and nothing after it.")


def values(name):
    return {e.get("name"): e.text for e in ET.parse(RES / "values" / name).getroot()}


def letters(text):
    return re.sub(r"[^\w]", "", text)


def trim(pcm):
    """Cuts the silence at both ends, so that the voice starts with the button press."""
    samples = array("h", pcm)
    loud = [i for i, s in enumerate(samples) if abs(s) > QUIET]
    return samples[max(0, loud[0] - EDGE):loud[-1] + EDGE].tobytes()


async def record(key, config, text):
    setup = {"setup": {
        "model": f"models/{config['live_model']}",
        "generationConfig": {"responseModalities": ["AUDIO"], "speechConfig": {
            "languageCode": config["live_language"],
            "voiceConfig": {"prebuiltVoiceConfig": {"voiceName": config["live_voice"]}}}},
        "systemInstruction": {"parts": [{"text": PROMPT}]},
        "outputAudioTranscription": {},
    }}
    pcm, said = b"", ""
    async with websockets.connect(URL, additional_headers={"x-goog-api-key": key}, max_size=None) as ws:
        await ws.send(json.dumps(setup))
        await ws.recv()
        await ws.send(json.dumps({"realtimeInput": {"text": f"Read this line aloud, word for word: «{text}»"}}))
        async for raw in ws:
            content = json.loads(raw).get("serverContent", {})
            said += content.get("outputTranscription", {}).get("text", "")
            for part in content.get("modelTurn", {}).get("parts", []):
                pcm += base64.b64decode(part.get("inlineData", {}).get("data", ""))
            if content.get("turnComplete"):
                return pcm, said.strip()


async def main():
    key = Path(sys.argv[1]).read_text().strip()
    config, strings = values("config.xml"), values("strings.xml")
    (RES / "raw").mkdir(exist_ok=True)
    for name in CLIPS:
        for _ in range(TRIES):
            pcm, said = await asyncio.wait_for(record(key, config, strings[name]), 40)
            print(f"{name}: wanted {strings[name]}\n{' ' * len(name)}    said {said}")
            if pcm and letters(said) == letters(strings[name]):
                break
        else:
            sys.exit(f"{name}: the voice did not say the exact text")
        pcm = trim(pcm)
        (RES / "raw" / f"{name}.pcm").write_bytes(pcm)
        print(f"{name}: {len(pcm) / 2 / RATE:.1f}s")


asyncio.run(main())
