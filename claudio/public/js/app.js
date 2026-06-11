/**
 * Claudio PWA — Vanilla JS frontend
 *
 * Three views: Player | Profile | Settings
 * Communicates via REST API + SSE event stream.
 * Zero framework dependencies.
 */

(function () {
  'use strict';

  // ── State ──
  const state = {
    connected: false,
    currentTrack: null,
    currentSegment: null,
    dailyPlan: null,
    prefs: {},
    messages: [],
    history: [],
    voiceEnabled: true,
    audioPlayer: null
  };

  // ── DOM refs ──
  const $ = (sel) => document.querySelector(sel);
  const $$ = (sel) => document.querySelectorAll(sel);

  const dom = {
    // Views
    playerView: $('#view-player'),
    profileView: $('#view-profile'),
    settingsView: $('#view-settings'),

    // Buttons
    btnPlayer: $('#btn-player'),
    btnProfile: $('#btn-profile'),
    btnSettings: $('#btn-settings'),

    // Player view
    coverArt: $('#cover-art'),
    trackTitle: $('#track-title'),
    trackArtist: $('#track-artist'),
    trackWhy: $('#track-why'),
    djMessage: $('#dj-message'),
    djText: $('#dj-text'),
    playlistPreview: $('#playlist-preview'),
    segmentTimeline: $('#segment-timeline'),
    loadingEl: $('#loading'),

    // Chat
    chatInput: $('#chat-input'),
    chatSend: $('#chat-send'),

    // Status
    indicator: $('#indicator'),
    statusText: $('#status-text'),
    statusTime: $('#status-time'),

    // Profile
    profileStats: $('#profile-stats'),

    // Settings
    settingsForm: $('#settings-form')
  };

  // ── View switching ──
  function showView(name) {
    $$('.view').forEach(v => v.classList.remove('active'));
    $$('.header-actions button').forEach(b => b.classList.remove('active'));

    const view = $('#view-' + name);
    if (view) view.classList.add('active');
    const btn = $('#btn-' + name);
    if (btn) btn.classList.add('active');

    if (name === 'profile') refreshProfile();
    if (name === 'settings') refreshSettings();
  }

  dom.btnPlayer?.addEventListener('click', () => showView('player'));
  dom.btnProfile?.addEventListener('click', () => showView('profile'));
  dom.btnSettings?.addEventListener('click', () => showView('settings'));

  // ── Clock ──
  function updateClock() {
    if (dom.statusTime) {
      dom.statusTime.textContent = new Date().toLocaleTimeString('zh-CN', {
        hour: '2-digit', minute: '2-digit'
      });
    }
  }
  setInterval(updateClock, 1000);
  updateClock();

  // ── SSE connection ──
  let eventSource = null;

  function connectSSE() {
    if (eventSource) {
      eventSource.close();
    }

    eventSource = new EventSource('/stream');

    eventSource.onopen = () => {
      state.connected = true;
      updateStatus('online', '已连接');
    };

    eventSource.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data);
        console.log('[Claudio] SSE message:', msg.type, msg);
        handleSSEMessage(msg);
      } catch (e) {
        console.warn('[Claudio] SSE parse error:', e);
      }
    };

    eventSource.onerror = () => {
      state.connected = false;
      updateStatus('offline', '连接断开，重新连接中...');
      // Auto-reconnect after 5s
      setTimeout(() => {
        if (eventSource && eventSource.readyState === EventSource.CLOSED) {
          connectSSE();
        }
      }, 5000);
    };
  }

  function handleSSEMessage(msg) {
    switch (msg.type) {
      case 'heartbeat':
        updateStatus('online', '已连接');
        break;

      case 'now-playing':
        state.currentTrack = msg.data;
        renderNowPlaying(msg.data);
        break;

      case 'dj-speaking':
        state.messages.push(msg.data);
        renderDjMessage(msg.data);
        break;

      case 'segment-start':
        state.currentSegment = msg.data;
        updateStatus('online', msg.data.label);
        renderSegments();
        break;

      case 'plan-generated':
        state.dailyPlan = msg.data;
        renderSegments();
        break;

      case 'error':
        console.error('SSE error:', msg.data);
        showToast(msg.data, 'error');
        break;
    }
  }

  function updateStatus(state, text) {
    if (dom.indicator) {
      dom.indicator.className = 'indicator ' + state;
    }
    if (dom.statusText) {
      dom.statusText.textContent = text;
    }
  }

  // ── API calls ──
  async function api(method, path, body) {
    const opts = {
      method,
      headers: { 'Content-Type': 'application/json' }
    };
    if (body) opts.body = JSON.stringify(body);

    const resp = await fetch(path, opts);
    if (!resp.ok) {
      const err = await resp.json().catch(() => ({ error: resp.statusText }));
      throw new Error(err.error || 'Request failed');
    }
    return resp.json();
  }

  const apiGet = (path) => api('GET', path);
  const apiPost = (path, body) => api('POST', path, body);
  const apiPut = (path, body) => api('PUT', path, body);

  // ── Player rendering ──
  function renderNowPlaying(data) {
    if (!data) return;

    // If data is a WsMessage-style with track + segue
    const track = data.track || data;
    const segue = data.segue || '';

    if (dom.trackTitle) dom.trackTitle.textContent = track.title || '—';
    if (dom.trackArtist) dom.trackArtist.textContent = track.artist || '';
    if (dom.coverArt) {
      if (track.coverUrl) {
        dom.coverArt.innerHTML = `<img src="${track.coverUrl}" alt="cover"
          style="width:100%;height:100%;border-radius:var(--radius);object-fit:cover">`;
      } else {
        dom.coverArt.textContent = '🎵';
      }
    }
    if (dom.trackWhy && segue) {
      dom.trackWhy.textContent = segue;
    }
  }

  function renderDjMessage(data) {
    let text = typeof data === 'string' ? data : (data.say || '');
    if (!text) return;

    // Dedupe: if we already played this exact text, skip
    if (text === _lastSpokenText && _isServerAudioActive()) {
      console.log('[Claudio] Duplicate text skipped');
      return;
    }

    _showDjText(text);

    const empty = document.getElementById('empty-state');
    if (empty) empty.style.display = 'none';

    if (data && data.play && data.play.length > 0) {
      renderPlaylist(data.play);
    }

    const plays = (data && data.play && data.play.length > 0) ? data.play : null;
    const serverAudio = (data && data.audio) ? data.audio : null;

    if (serverAudio) {
      _lastSpokenText = text;
      playServerAudio(serverAudio, plays);
    } else {
      // No server audio → use browser TTS as fallback ONLY if nothing is playing
      if (!_isServerAudioActive()) {
        speak(text, plays);
      }
    }
  }

  let _lastSpokenText = null;

  function _showDjText(text) {
    if (dom.djText) dom.djText.textContent = text;
    if (dom.djMessage) {
      dom.djMessage.style.display = 'block';
      dom.djMessage.classList.add('fade-in');
      setTimeout(() => dom.djMessage?.classList.remove('fade-in'), 300);
    }
  }

  // ── Voice (Web Speech API) ──
  const speechSynth = window.speechSynthesis;

  function speak(text, plays) {
    if (!state.voiceEnabled) return;
    if (_isServerAudioActive()) return;

    if (!speechSynth) {
      console.warn('[Claudio] speechSynthesis not available');
      if (plays) scheduleAutoPlay(plays);
      return;
    }

    const clean = text.replace(/[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\u{1F900}-\u{1F9FF}\u{200D}\u{FE0F}]/gu, '').trim();
    if (!clean) {
      if (plays) scheduleAutoPlay(plays);
      return;
    }

    stopAllAudio();

    const utter = new SpeechSynthesisUtterance(clean);
    utter.lang = 'zh-CN';
    utter.rate = 0.9;
    utter.pitch = 1.0;
    utter.volume = 1.0;

    const voices = speechSynth.getVoices();
    if (voices.length > 0) {
      const zh = voices.find(v => v.lang.startsWith('zh-CN')) || voices.find(v => v.lang.startsWith('zh'));
      if (zh) utter.voice = zh;
    }

    speechSynth.speak(utter);

    // KEY: start music 3s after speech starts, don't wait for it to end
    if (plays && plays.length > 0) {
      scheduleAutoPlay(plays);
    }
  }

  // ── Server-side TTS audio playback ──
  let _ttsAudio = null;
  let _ttsPlaying = false;

  function _isServerAudioActive() {
    return _ttsPlaying;
  }

  function playServerAudio(base64, plays) {
    if (!base64) return;
    if (!state.voiceEnabled) return;

    // SET FLAG FIRST — atomic guard against concurrent speak() / renderDjMessage
    _ttsPlaying = true;

    // Clean up previous audio
    if (_ttsAudio) { _ttsAudio.pause(); _ttsAudio = null; }
    speechSynth?.cancel();
    clearAutoPlay();

    const audio = new Audio('data:audio/mpeg;base64,' + base64);
    audio.volume = 1.0;
    _ttsAudio = audio;

    audio.play().then(() => {
      console.log('[Claudio] Server TTS playing');
    }).catch(e => {
      console.warn('[Claudio] Server TTS play failed:', e.message);
      _ttsPlaying = false;
      _ttsAudio = null;
      if (plays) scheduleAutoPlay(plays);
      return;
    });

    audio.addEventListener('ended', () => {
      console.log('[Claudio] Server TTS ended');
      _ttsPlaying = false;
      _ttsAudio = null;
    });

    audio.addEventListener('error', () => {
      console.warn('[Claudio] Server TTS error');
      _ttsPlaying = false;
      _ttsAudio = null;
    });

    // KEY: start music 3s after podcast STARTS, don't wait for it to end
    if (plays && plays.length > 0) {
      console.log('[Claudio] Music will auto-play in 3s (podcast continues)');
      scheduleAutoPlay(plays);
    }
  }

  function stopAllAudio() {
    if (_ttsAudio) {
      _ttsAudio.pause();
      _ttsAudio = null;
    }
    _ttsPlaying = false;
    _lastSpokenText = null;
    speechSynth?.cancel();
    clearAutoPlay();
  }

  // ── Auto-play: wait 3s, then play first track ──
  let _autoPlayTimer = null;

  function scheduleAutoPlay(plays) {
    if (!plays || plays.length === 0) return;
    clearAutoPlay();
    console.log('[Claudio] Scheduling auto-play in 3s...');
    _autoPlayTimer = setTimeout(() => {
      _autoPlayTimer = null;
      console.log('[Claudio] Auto-playing first track');
      playTrack(plays[0]);
    }, 3000);
  }

  function clearAutoPlay() {
    if (_autoPlayTimer) {
      clearTimeout(_autoPlayTimer);
      _autoPlayTimer = null;
    }
  }

  // Voice toggle
  const btnVoice = document.getElementById('btn-toggle-voice');
  if (btnVoice) {
    btnVoice.addEventListener('click', () => {
      state.voiceEnabled = !state.voiceEnabled;
      btnVoice.textContent = state.voiceEnabled ? '🔊' : '🔇';
      if (!state.voiceEnabled) {
        stopAllAudio();
      }
      showToast(state.voiceEnabled ? '语音已开启' : '语音已关闭', 'info');
    });
  }

  function renderPlaylist(plays) {
    if (!dom.playlistPreview) return;
    state._playlist = plays;
    dom.playlistPreview.innerHTML = plays.map((p, i) => `
      <div class="track-item fade-in" style="animation-delay:${i * 50}ms"
           data-index="${i}" onclick="window._claudioPlayTrack(${i})"
           title="点击播放 ${escHtml(p.title)}">
        <span class="track-num">${i + 1}</span>
        <div class="track-info">
          <div class="name">${escHtml(p.title)}</div>
          <div class="artist">${escHtml(p.artist)}</div>
        </div>
        <span class="track-duration">${fmtDuration(p.duration)}</span>
      </div>
    `).join('');
  }

  // ── Audio player ──
  window._claudioPlayTrack = function(index) {
    const track = state._playlist && state._playlist[index];
    if (!track) return;
    playTrack(track);
  };

  async function playTrack(track) {
    const audio = document.getElementById('audio-player');
    const controls = document.getElementById('audio-controls');
    if (!audio) return;

    // Update now-playing display immediately
    if (dom.trackTitle) dom.trackTitle.textContent = track.title || '加载中...';
    if (dom.trackArtist) dom.trackArtist.textContent = track.artist || '';
    if (controls) controls.style.display = 'block';
    showToast('正在搜索: ' + track.title + ' - ' + track.artist, 'info');

    // Resolve via backend: search NCM by title + artist → get real track → get playable URL
    let url = null;
    try {
      const resolved = await apiPost('/api/resolve', {
        title: track.title,
        artist: track.artist || ''
      });
      console.log('[Claudio] resolve result:', resolved);

      if (resolved.url) {
        url = resolved.url;
        // Update display with real metadata
        if (dom.trackTitle) dom.trackTitle.textContent = resolved.title || track.title;
        if (dom.trackArtist) dom.trackArtist.textContent = resolved.artist || track.artist;
        if (dom.coverArt && resolved.coverUrl) {
          dom.coverArt.innerHTML = `<img src="${resolved.coverUrl}" alt="cover"
            style="width:100%;height:100%;border-radius:var(--radius);object-fit:cover">`;
        }
      } else {
        showToast(resolved.hint || 'NCM 不可用，请启动 Docker', 'error');
      }
    } catch (e) {
      console.warn('[Claudio] resolve failed:', e);
      showToast('搜索歌曲失败: ' + e.message, 'error');
    }

    if (url) {
      audio.src = url;
      audio.play().then(() => {
        showToast('正在播放: ' + track.title, 'success');
      }).catch(e => {
        console.warn('[Claudio] audio play failed:', e);
        showToast('播放失败，请点击页面后再试', 'error');
      });
    }
  }

  // Play/pause button
  const btnPlayPause = document.getElementById('btn-play-pause');
  const audioPlayer = document.getElementById('audio-player');
  if (btnPlayPause && audioPlayer) {
    btnPlayPause.addEventListener('click', () => {
      if (audioPlayer.paused) {
        audioPlayer.play().catch(() => {});
        btnPlayPause.textContent = '⏸';
      } else {
        audioPlayer.pause();
        btnPlayPause.textContent = '▶';
      }
    });
    audioPlayer.addEventListener('play', () => { btnPlayPause.textContent = '⏸'; });
    audioPlayer.addEventListener('pause', () => { btnPlayPause.textContent = '▶'; });
  }

  function renderSegments() {
    if (!dom.segmentTimeline || !state.dailyPlan) return;

    const segments = state.dailyPlan.segments || [];
    dom.segmentTimeline.innerHTML = segments.map(seg => {
      const isActive = state.currentSegment && state.currentSegment.id === seg.id;
      const isCompleted = seg.completed;
      let cls = 'segment-chip';
      if (isActive) cls += ' active';
      if (isCompleted) cls += ' completed';
      return `
        <div class="${cls}">
          <div class="time">${seg.time}</div>
          <div>${seg.label}</div>
        </div>
      `;
    }).join('');
  }

  // ── Chat ──

  async function sendMessage(text) {
    if (!text.trim()) return;

    console.log('[Claudio] sendMessage: ' + text);
    dom.chatSend.disabled = true;
    dom.chatInput.disabled = true;
    showLoading(true);

    try {
      console.log('[Claudio] calling /api/chat...');
      const result = await apiPost('/api/chat', { message: text });
      console.log('[Claudio] chat response:', result);

      // Render DJ response (voice + music are handled inside)
      if (result.say) {
        renderDjMessage(result);
      }
      if (result.play && result.play.length > 0) {
        // renderDjMessage already renders playlist, but ensure it renders here too
        if (!state._playlist || state._playlist.length === 0) {
          renderPlaylist(result.play);
        }
      }

      dom.chatInput.value = '';
      dom.chatInput.focus();
    } catch (err) {
      console.error('[Claudio] send error:', err);
      showToast('发送失败: ' + err.message, 'error');
    } finally {
      dom.chatSend.disabled = false;
      dom.chatInput.disabled = false;
      showLoading(false);
    }
  }

  dom.chatSend?.addEventListener('click', () => {
    sendMessage(dom.chatInput.value);
  });

  dom.chatInput?.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      sendMessage(dom.chatInput.value);
    }
  });

  // ── Profile ──
  async function refreshProfile() {
    if (!dom.profileStats) return;

    try {
      const [now, prefs] = await Promise.all([
        apiGet('/api/now'),
        apiGet('/api/prefs')
      ]);

      state.prefs = prefs;

      const segmentName = now.segment ? now.segment.label : '空闲';
      const planSegments = now.plan ? (now.plan.segments || []).length : 0;

      dom.profileStats.innerHTML = `
        <div class="profile-stat">
          <span class="label">DJ 名字</span>
          <span class="value">${escHtml(prefs.djName || 'Claudio')}</span>
        </div>
        <div class="profile-stat">
          <span class="label">当前时段</span>
          <span class="value">${segmentName}</span>
        </div>
        <div class="profile-stat">
          <span class="label">今日时段</span>
          <span class="value">${planSegments} 个</span>
        </div>
        <div class="profile-stat">
          <span class="label">累计播放</span>
          <span class="value">${now.totalPlays || 0} 首</span>
        </div>
        <div class="profile-stat">
          <span class="label">声音风格</span>
          <span class="value">${escHtml(prefs.voiceStyle || 'warm')}</span>
        </div>
        <div class="profile-stat">
          <span class="label">发现模式</span>
          <span class="value">${prefs.volumeDiscovery || 30}% 新歌</span>
        </div>
      `;
    } catch (err) {
      console.warn('Profile refresh failed:', err);
    }
  }

  // ── Settings ──
  async function refreshSettings() {
    if (!dom.settingsForm) return;

    try {
      state.prefs = await apiGet('/api/prefs');
      renderSettings(state.prefs);
    } catch (err) {
      console.warn('Settings refresh failed:', err);
    }
  }

  function renderSettings(prefs) {
    if (!dom.settingsForm) return;

    dom.settingsForm.innerHTML = `
      <div class="settings-group">
        <h3>🎙️ DJ 设置</h3>
        <div class="setting-row">
          <div>
            <div class="label">DJ 名字</div>
            <div class="desc">Claudio 怎么称呼自己</div>
          </div>
          <input type="text" id="set-djname" value="${escHtml(prefs.djName || 'Claudio')}"
            style="background:var(--bg-secondary);border:1px solid var(--border);color:var(--text-primary);
            padding:6px 12px;border-radius:8px;width:120px;font-size:13px">
        </div>
        <div class="setting-row">
          <div>
            <div class="label">语音风格</div>
          </div>
          <select id="set-voice">
            <option value="warm" ${prefs.voiceStyle === 'warm' ? 'selected' : ''}>温暖</option>
            <option value="crisp" ${prefs.voiceStyle === 'crisp' ? 'selected' : ''}>清脆</option>
            <option value="dramatic" ${prefs.voiceStyle === 'dramatic' ? 'selected' : ''}>戏剧</option>
            <option value="chill" ${prefs.voiceStyle === 'chill' ? 'selected' : ''}>慵懒</option>
          </select>
        </div>
        <div class="setting-row">
          <div>
            <div class="label">双语模式</div>
            <div class="desc">中英混合播报</div>
          </div>
          <label class="toggle">
            <input type="checkbox" id="set-bilingual" ${prefs.bilingual ? 'checked' : ''}>
            <span class="slider"></span>
          </label>
        </div>
      </div>

      <div class="settings-group">
        <h3>🎵 音乐偏好</h3>
        <div class="setting-row">
          <div>
            <div class="label">每段歌曲数</div>
          </div>
          <input type="range" id="set-songs-per-block" min="1" max="10"
            value="${prefs.songsPerBlock || 3}"
            oninput="document.getElementById('songs-val').textContent=this.value">
          <span id="songs-val" style="font-family:var(--font-mono);font-size:13px;width:20px">
            ${prefs.songsPerBlock || 3}</span>
        </div>
        <div class="setting-row">
          <div>
            <div class="label">新歌探索比例</div>
            <div class="desc">推荐中没听过的歌占比</div>
          </div>
          <input type="range" id="set-discovery" min="0" max="100"
            value="${prefs.volumeDiscovery || 30}"
            oninput="document.getElementById('disc-val').textContent=this.value+'%'">
          <span id="disc-val" style="font-family:var(--font-mono);font-size:13px">
            ${prefs.volumeDiscovery || 30}%</span>
        </div>
      </div>

      <div class="settings-group">
        <h3>🔊 播放</h3>
        <div class="setting-row">
          <div>
            <div class="label">自动播放</div>
            <div class="desc">时段开始时自动播歌</div>
          </div>
          <label class="toggle">
            <input type="checkbox" id="set-autoplay" ${prefs.autoPlay ? 'checked' : ''}>
            <span class="slider"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <div class="label">淡入淡出</div>
          </div>
          <label class="toggle">
            <input type="checkbox" id="set-fade" ${prefs.fadeBetweenTracks ? 'checked' : ''}>
            <span class="slider"></span>
          </label>
        </div>
        <div class="setting-row">
          <div>
            <div class="label">默认音量</div>
          </div>
          <input type="range" id="set-volume" min="0" max="100"
            value="${prefs.defaultVolume || 70}"
            oninput="document.getElementById('vol-val').textContent=this.value+'%'">
          <span id="vol-val" style="font-family:var(--font-mono);font-size:13px">
            ${prefs.defaultVolume || 70}%</span>
        </div>
      </div>

      <button id="save-settings" style="
        width:100%;padding:14px;background:var(--accent);color:white;border:none;
        border-radius:var(--radius);font-size:15px;font-weight:600;cursor:pointer;
        margin-top:8px">保存设置</button>
    `;

    // Bind save button
    $('#save-settings')?.addEventListener('click', saveSettings);
  }

  async function saveSettings() {
    const prefs = {
      djName: $('#set-djname')?.value || 'Claudio',
      voiceStyle: $('#set-voice')?.value || 'warm',
      bilingual: $('#set-bilingual')?.checked ?? true,
      songsPerBlock: parseInt($('#set-songs-per-block')?.value) || 3,
      volumeDiscovery: parseInt($('#set-discovery')?.value) || 30,
      autoPlay: $('#set-autoplay')?.checked ?? true,
      fadeBetweenTracks: $('#set-fade')?.checked ?? true,
      defaultVolume: parseInt($('#set-volume')?.value) || 70
    };

    try {
      await apiPut('/api/prefs', prefs);
      state.prefs = prefs;
      showToast('设置已保存 ✓', 'success');
    } catch (err) {
      showToast('保存失败: ' + err.message, 'error');
    }
  }

  // ── Initial data load ──
  async function loadInitialData() {
    try {
      const [plan, prefs] = await Promise.all([
        apiGet('/api/plan/today'),
        apiGet('/api/prefs')
      ]);

      state.dailyPlan = plan;
      state.prefs = prefs;

      if (plan && plan.segments) {
        renderSegments();
      }
    } catch (err) {
      console.warn('Initial data load failed:', err);
    }
  }

  // ── Toast notification ──
  function showToast(message, type) {
    // Simple toast: create, show, remove
    const toast = document.createElement('div');
    toast.className = 'toast toast-' + (type || 'info');
    toast.textContent = message;
    Object.assign(toast.style, {
      position: 'fixed',
      bottom: '80px',
      left: '50%',
      transform: 'translateX(-50%)',
      background: type === 'error' ? 'var(--danger)' : 'var(--success)',
      color: 'white',
      padding: '10px 20px',
      borderRadius: '20px',
      fontSize: '14px',
      zIndex: '9999',
      animation: 'fadeIn 0.3s ease',
      boxShadow: 'var(--shadow)'
    });
    document.body.appendChild(toast);
    setTimeout(() => {
      toast.style.opacity = '0';
      toast.style.transition = 'opacity 0.3s';
      setTimeout(() => toast.remove(), 300);
    }, 2500);
  }

  function showLoading(show) {
    if (dom.loadingEl) {
      dom.loadingEl.style.display = show ? 'flex' : 'none';
    }
  }

  // ── Helpers ──
  function escHtml(str) {
    if (!str) return '';
    const div = document.createElement('div');
    div.textContent = str;
    return div.innerHTML;
  }

  function fmtDuration(ms) {
    if (!ms) return '--:--';
    const totalSec = Math.floor(ms / 1000);
    const min = Math.floor(totalSec / 60);
    const sec = totalSec % 60;
    return min + ':' + String(sec).padStart(2, '0');
  }

  // ── Initialize ──
  function init() {
    console.log('🎵 Claudio PWA initializing...');

    // DOM diagnostic
    console.log('[Claudio] DOM check: chatInput=' + !!dom.chatInput + ' chatSend=' + !!dom.chatSend +
                ' djMessage=' + !!dom.djMessage + ' djText=' + !!dom.djText);

    // Expose send function for onclick handler in HTML
    window._claudioSend = function() {
      const val = dom.chatInput?.value;
      console.log('[Claudio] _claudioSend() called from HTML onclick, value=' + val);
      sendMessage(val || '');
    };

    // Register service worker
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('/sw.js').catch(() => {});
    }

    // Connect SSE
    connectSSE();

    // Load initial data
    loadInitialData();

    // Show player view by default
    showView('player');

    // Auto-refresh profile every 30s if visible
    setInterval(() => {
      if (dom.profileView?.classList.contains('active')) {
        refreshProfile();
      }
    }, 30000);

    console.log('🎵 Claudio ready!');
  }

  // Start when DOM is ready
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }

})();
