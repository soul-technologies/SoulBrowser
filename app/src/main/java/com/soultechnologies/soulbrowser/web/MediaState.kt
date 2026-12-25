package com.soultechnologies.soulbrowser.web

/**
 * Tells the app when a page starts, pauses or finishes playing something.
 *
 * The app has to know that on its own: a WebView cannot be asked "are you playing?" from the
 * outside, and the answer decides whether the page may be paused when the browser leaves the
 * screen, whether the playback service runs, and whether the mini player is shown. Events are
 * listened for in the capture phase so a site that stops propagation does not hide them.
 */
object MediaState {

    /** The name the page uses to reach the app. */
    const val BRIDGE = "SoulMedia"

    val SCRIPT: String = """
(function(){
  if (window.__sbs) return;
  window.__sbs = 1;
  function kindOf(el){
    if (!el || !el.tagName) return '';
    var t = el.tagName;
    if (t === 'VIDEO') return 'video';
    if (t === 'AUDIO') return 'audio';
    return '';
  }
  function report(state, el){
    var kind = kindOf(el);
    if (!kind) return;
    var title = document.title || location.hostname || '';
    try { SoulMedia.report(state, kind, title); } catch (e) {}
  }
  document.addEventListener('play', function(e){ report('playing', e.target); }, true);
  document.addEventListener('playing', function(e){ report('playing', e.target); }, true);
  document.addEventListener('pause', function(e){
    if (e.target && e.target.ended) return;
    report('paused', e.target);
  }, true);
  document.addEventListener('ended', function(e){ report('ended', e.target); }, true);
  window.__sbToggle = function(play){
    var els = document.querySelectorAll('video,audio');
    for (var i = 0; i < els.length; i++) {
      try { if (play) { els[i].play(); } else { els[i].pause(); } } catch (e) {}
    }
    return true;
  };
  window.__sbPlaying = function(){
    var els = document.querySelectorAll('video,audio');
    for (var i = 0; i < els.length; i++) {
      if (!els[i].paused && !els[i].ended) return true;
    }
    return false;
  };
})();
"""
}
