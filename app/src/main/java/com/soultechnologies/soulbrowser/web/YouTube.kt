package com.soultechnologies.soulbrowser.web

/**
 * YouTube's ads, handled the way the maintained open-source filters handle them.
 *
 * Two parts, both inside the page and both invisible from outside:
 *
 * 1. The player's own response is cleaned before YouTube's player reads it. YouTube's web player
 *    asks its server for a player response and that JSON carries the ad breaks (`adPlacements`,
 *    `adSlots`, `playerAds`, `adBreakHeartbeatParams`). uBlock Origin's YouTube filters do exactly
 *    this today, with its `json-prune-fetch-response` / `json-prune-xhr-response` scriptlets on
 *    `player`, `get_watch`, `playlist` and `resolve_url`. Here the same pruning is done by wrapping
 *    fetch and XMLHttpRequest, and the wrappers report themselves as native code.
 * 2. A player watcher: while the player reports an ad (`ad-showing` / `ad-interrupting`), it
 *    presses the skip button when one appears, jumps the ad to its end, hides the overlay banners,
 *    and puts the speed back to normal when the ad is over.
 *
 * What this cannot do: an ad stitched into the video stream by the server (SSAI) is part of the
 * same media, so there is no separate request to block and no boundary to jump over.
 */
object YouTube {

    fun isYouTube(url: String): Boolean {
        val host = try {
            java.net.URI(url).host ?: return false
        } catch (e: Throwable) {
            return false
        }
        val h = host.lowercase()
        return h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtube-nocookie.com" ||
            h.endsWith(".youtube-nocookie.com") || h == "youtu.be"
    }

    /** The script injected into every YouTube page before its own player code runs. */
    val SCRIPT: String = """
(function(){
  if (window.__sby) return;
  window.__sby = 1;
  var AD_KEYS = ['adPlacements','adSlots','playerAds','playerAdParams','adBreakHeartbeatParams','adParams','legacyImportant'];
  function pruneAd(o, depth){
    if (!o || typeof o !== 'object' || depth > 3) return;
    try {
      for (var i = 0; i < AD_KEYS.length; i++) { delete o[AD_KEYS[i]]; }
      if (o.playerResponse) pruneAd(o.playerResponse, depth + 1);
      if (o.player) pruneAd(o.player, depth + 1);
      if (o.response) pruneAd(o.response, depth + 1);
      var we = o.endpoint && o.endpoint.watchEndpoint;
      if (we && we.unserializedPrefetchData && we.unserializedPrefetchData.playerResponse) {
        pruneAd(we.unserializedPrefetchData.playerResponse, depth + 1);
      }
      var w2 = o.watchEndpoint;
      if (w2 && w2.unserializedPrefetchData && w2.unserializedPrefetchData.playerResponse) {
        pruneAd(w2.unserializedPrefetchData.playerResponse, depth + 1);
      }
      if (Array.isArray(o)) {
        for (var j = 0; j < o.length && j < 40; j++) pruneAd(o[j], depth + 1);
      }
    } catch (e) {}
  }
  var AD_URL = /\/youtubei\/v1\/(player|get_watch|playlist|next|resolve_url)|\/get_midroll_info|\/youtubei\/v1\/updated_metadata/;
  function looksLikeJson(r){
    try { return ((r.headers.get('content-type') || '')).indexOf('json') >= 0; } catch (e) { return false; }
  }
  function hideNative(fn){
    try { Object.defineProperty(fn, 'toString', { value: function(){ return 'function ' + (fn.__n || 'fetch') + '() { [native code] }'; } }); } catch (e) {}
  }
  var of = window.fetch;
  if (of) {
    var nf = function(input, init){
      var url = (typeof input === 'string') ? input : ((input && input.url) || '');
      var p = of.apply(this, arguments);
      if (!AD_URL.test(url)) return p;
      return p.then(function(resp){
        if (!resp || !looksLikeJson(resp)) return resp;
        return resp.clone().text().then(function(text){
          var data;
          try { data = JSON.parse(text); } catch (e) { return resp; }
          pruneAd(data, 0);
          return new Response(JSON.stringify(data), { status: resp.status, statusText: resp.statusText, headers: resp.headers });
        });
      });
    };
    nf.__n = 'fetch';
    hideNative(nf);
    window.fetch = nf;
  }
  var oo = XMLHttpRequest.prototype.open;
  var os = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function(method, url){
    try { this.__sbUrl = url || ''; } catch (e) {}
    return oo.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function(){
    var xhr = this;
    try {
      if (AD_URL.test(xhr.__sbUrl || '')) {
        xhr.addEventListener('readystatechange', function(){
          if (xhr.readyState !== 4 || xhr.__sbDone) return;
          xhr.__sbDone = 1;
          try {
            var rt = xhr.responseType;
            if ((rt === '' || rt === 'text') && typeof xhr.responseText === 'string' && xhr.responseText.length > 2) {
              var data = JSON.parse(xhr.responseText);
              pruneAd(data, 0);
              var text = JSON.stringify(data);
              Object.defineProperty(xhr, 'responseText', { value: text, configurable: true });
              Object.defineProperty(xhr, 'response', { value: text, configurable: true });
            }
          } catch (e) {}
        });
      }
    } catch (e) {}
    return os.apply(this, arguments);
  };
  hideNative(XMLHttpRequest.prototype.open);
  hideNative(XMLHttpRequest.prototype.send);
  function cleanInitial(){
    try { if (window.ytInitialPlayerResponse) pruneAd(window.ytInitialPlayerResponse, 0); } catch (e) {}
  }
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', cleanInitial);
  } else { cleanInitial(); }
  function tick(){
    try {
      var player = document.querySelector('.html5-video-player');
      var video = document.querySelector('video.html5-main-video') || document.querySelector('video');
      if (player && video) {
        var ad = player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting');
        if (ad) {
          var boxes = document.querySelectorAll('.ytp-ad-overlay-container, .ytp-ad-image-overlay, .ytp-ad-text-overlay, .ytp-ad-module, .video-ads');
          for (var i = 0; i < boxes.length; i++) { try { boxes[i].style.display = 'none'; } catch (e) {} }
          var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
          if (skip) { try { skip.click(); } catch (e) {} }
          if (isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.25) {
            try { video.currentTime = video.duration - 0.1; } catch (e) {}
          }
          if (video.playbackRate < 8) { try { video.playbackRate = 8; } catch (e) {} }
        } else if (video.playbackRate > 2) {
          try { video.playbackRate = 1; } catch (e) {}
        }
      }
    } catch (e) {}
    setTimeout(tick, 400);
  }
  setTimeout(tick, 500);
})();
"""
}
