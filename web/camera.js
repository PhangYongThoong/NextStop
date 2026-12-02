/* NextStop - AI passenger camera (driver page).
   The driver's phone camera counts the people on the bus with the COCO-SSD object
   detection model (TensorFlow.js). Everything runs inside the browser on the phone:
   pictures never leave the device, only the number of people is sent to the Java
   backend (POST /api/driver/camera -> TransitSystem.updateOccupancyFromCamera).
   The model files are stored in web/vendor, so no outside website is needed. */
'use strict';

const AICamera = {
  model: null,
  stream: null,
  running: false,
  counts: [],          // last few counts, smoothed with a median
  lastSent: null,
  lastSentAt: 0,
  getBus: null,        // set by app.js: returns the driver's bus { capacity, reserved, plate }
  onCount: null,       // set by app.js: called after the backend accepted a count

  /** Loads TensorFlow.js and the COCO-SSD model the first time (about 20 MB from this server). */
  async loadModel() {
    if (this.model) return this.model;
    this.status(t('cam_loading'), '');
    await loadScriptOnce('/vendor/tfjs/tf.min.js');
    await loadScriptOnce('/vendor/coco-ssd/coco-ssd.min.js');
    this.model = await cocoSsd.load({ base: 'lite_mobilenet_v2', modelUrl: '/vendor/coco-ssd/model/model.json' });
    return this.model;
  },

  status(text, cls) {
    const el = $('#camStatus');
    if (el) { el.textContent = text; el.className = 'cam-status ' + (cls || ''); }
  },

  /** People (score >= 0.5) found in a video frame or image; draws their boxes on the overlay canvas. */
  async detect(source, width, height) {
    const preds = await this.model.detect(source, 60, 0.5);
    const people = preds.filter(p => p.class === 'person');
    const canvas = $('#camCanvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    ctx.clearRect(0, 0, width, height);
    if (source instanceof HTMLImageElement) ctx.drawImage(source, 0, 0, width, height);
    ctx.lineWidth = Math.max(2, width / 200);
    ctx.font = `bold ${Math.max(12, width / 40)}px system-ui, sans-serif`;
    people.forEach((p, i) => {
      const [x, y, w, h] = p.bbox;
      ctx.strokeStyle = '#22c55e';
      ctx.strokeRect(x, y, w, h);
      ctx.fillStyle = '#22c55e';
      ctx.fillRect(x, y - 20, 34, 20);
      ctx.fillStyle = '#fff';
      ctx.fillText(String(i + 1), x + 6, y - 5);
    });
    return people.length;
  },

  /** Shows the count, and sends it to the backend when it changed (at most every 4 seconds). */
  async report(count, force) {
    const bus = this.getBus ? this.getBus() : null;
    if (!bus) { this.status(t('cam_no_bus'), 'warn'); return; }
    const sendCount = Math.min(count, bus.capacity);
    const free = Math.max(0, bus.capacity - sendCount - bus.reserved);
    if (count > bus.capacity) this.status(t('cam_over', { n: count, cap: bus.capacity }), 'warn');
    else this.status(t('cam_count', { n: count, free }), 'ok');
    const now = Date.now();
    if (sendCount === this.lastSent || (!force && now - this.lastSentAt < 4000)) return;
    this.lastSent = sendCount;
    this.lastSentAt = now;
    try {
      await Api.call('/api/driver/camera', { count: sendCount });
      if (this.onCount) this.onCount(sendCount);
    } catch (err) {
      this.status(err.message, 'warn');
    }
  },

  async start() {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia || !window.isSecureContext) {
      return showError({ title: t('cam_https'), message: t('cam_https_msg') });
    }
    try {
      $('#camView').classList.remove('hidden');
      await this.loadModel();
      this.stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
    } catch (err) {
      $('#camView').classList.add('hidden');
      this.status(t('cam_error', { msg: err.message || err }), 'warn');
      return;
    }
    const video = $('#camVideo');
    video.srcObject = this.stream;
    await video.play();
    video.classList.remove('hidden');
    this.running = true;
    this.counts = [];
    $('#camBtn').textContent = t('cam_stop');
    this.loop();
  },

  async loop() {
    if (!this.running) return;
    const video = $('#camVideo');
    if (video.videoWidth) {
      try {
        const n = await this.detect(video, video.videoWidth, video.videoHeight);
        this.counts.push(n);
        if (this.counts.length > 5) this.counts.shift();
        const sorted = this.counts.slice().sort((a, b) => a - b);
        await this.report(sorted[Math.floor(sorted.length / 2)], false);   // median of the last 5 frames
      } catch (err) {
        this.status(t('cam_error', { msg: err.message || err }), 'warn');
      }
    }
    setTimeout(() => this.loop(), 700);
  },

  stop() {
    this.running = false;
    if (this.stream) this.stream.getTracks().forEach(tr => tr.stop());
    this.stream = null;
    const view = $('#camView');
    if (view) view.classList.add('hidden');
    const btn = $('#camBtn');
    if (btn) btn.textContent = t('cam_start');
  },

  toggle() { return this.running ? this.stop() : this.start(); },

  /** Counts the people in a chosen photo (for testing or a demo without a crowd). */
  async photo(file) {
    if (!file) return;
    this.stop();
    $('#camView').classList.remove('hidden');
    $('#camVideo').classList.add('hidden');
    try {
      await this.loadModel();
      const img = new Image();
      img.src = URL.createObjectURL(file);
      await img.decode();
      const n = await this.detect(img, img.naturalWidth, img.naturalHeight);
      await this.report(n, true);
    } catch (err) {
      this.status(t('cam_error', { msg: err.message || err }), 'warn');
    }
  }
};

/** Adds a <script> once and waits until it has loaded. */
function loadScriptOnce(src) {
  if (document.querySelector(`script[data-src="${src}"]`)) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const s = document.createElement('script');
    s.src = src;
    s.dataset.src = src;
    s.onload = resolve;
    s.onerror = () => reject(new Error('Could not load ' + src));
    document.head.appendChild(s);
  });
}
