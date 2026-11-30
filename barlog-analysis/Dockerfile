# BarLog pose-analysis service for Hugging Face Spaces (Docker SDK, free CPU: 2 vCPU, 16 GB RAM).
# See docs/DEPLOYMENT.md. Versions match requirements.txt, tested together.

FROM python:3.14-slim-bookworm

# System libraries OpenCV needs (OpenCV comes with Ultralytics)
RUN apt-get update && apt-get install -y --no-install-recommends libgl1 libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*

# Spaces run the container as user 1000
RUN useradd -m -u 1000 user
ENV HOME=/home/user PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1 YOLO_CONFIG_DIR=/tmp/ultralytics
WORKDIR /app

COPY requirements.txt .
RUN pip install --index-url https://download.pytorch.org/whl/cpu torch==2.15.0 torchvision==0.29.2 \
    && pip install -r requirements.txt

# Bake the pretrained weights into the image, so a Space waking up never downloads them
RUN python -c "from ultralytics import YOLO; YOLO('yolo11n-pose.pt')" && test -f /app/yolo11n-pose.pt
ENV POSE_MODEL=/app/yolo11n-pose.pt PRELOAD_MODEL=1 YOLO_OFFLINE=1

COPY barlog_analysis barlog_analysis
USER user
EXPOSE 7860
CMD ["uvicorn", "barlog_analysis.app:app", "--host", "0.0.0.0", "--port", "7860"]
