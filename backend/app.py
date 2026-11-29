
import os
import uuid
import shutil
import subprocess
from pathlib import Path

from fastapi import FastAPI, UploadFile, File, HTTPException
from fastapi.staticfiles import StaticFiles

app = FastAPI(title="AI Clipping Studio API")

BASE_DIR = Path(__file__).resolve().parent
UPLOAD_DIR = BASE_DIR / "uploads"
CLIP_DIR = BASE_DIR / "static" / "clips"

UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
CLIP_DIR.mkdir(parents=True, exist_ok=True)

app.mount("/static", StaticFiles(directory=str(BASE_DIR / "static")), name="static")


@app.get("/")
def home():
    return {
        "status": "online",
        "message": "AI Clipping Studio backend is running"
    }


@app.post("/api/clip")
async def create_clips(video: UploadFile = File(...)):
    if not video.filename:
        raise HTTPException(status_code=400, detail="No video selected")

    job_id = uuid.uuid4().hex
    input_path = UPLOAD_DIR / f"{job_id}.mp4"

    try:
        with input_path.open("wb") as buffer:
            shutil.copyfileobj(video.file, buffer)

        probe = subprocess.run(
            [
                "ffprobe",
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                str(input_path)
            ],
            capture_output=True,
            text=True,
            check=True
        )

        duration = float(probe.stdout.strip())

        if duration < 5:
            raise HTTPException(
                status_code=400,
                detail="Video is too short"
            )

        clip_length = 30
        clips = []
        clip_count = min(10, max(1, int(duration // clip_length)))

        for index in range(clip_count):
            start = index * clip_length
            output_name = f"{job_id}_{index + 1}.mp4"
            output_path = CLIP_DIR / output_name

            subprocess.run(
                [
                    "ffmpeg",
                    "-y",
                    "-ss", str(start),
                    "-i", str(input_path),
                    "-t", str(clip_length),
                    "-c:v", "libx264",
                    "-preset", "veryfast",
                    "-c:a", "aac",
                    "-movflags", "+faststart",
                    str(output_path)
                ],
                capture_output=True,
                text=True,
                check=True
            )

            clips.append({
                "name": f"Clip {index + 1}",
                "url": f"/static/clips/{output_name}",
                "start_seconds": start,
                "duration_seconds": min(clip_length, duration - start)
            })

        return {
            "status": "success",
            "clips": clips
        }

    except subprocess.CalledProcessError as error:
        raise HTTPException(
            status_code=500,
            detail="Video processing failed. FFmpeg may be unavailable."
        )
    except ValueError:
        raise HTTPException(
            status_code=400,
            detail="Could not read video duration"
        )
    finally:
        await video.close()
        if input_path.exists():
            input_path.unlink()
