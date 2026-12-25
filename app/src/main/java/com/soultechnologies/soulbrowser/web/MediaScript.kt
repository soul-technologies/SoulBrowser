package com.soultechnologies.soulbrowser.web

/**
 * A long press on a video or an audio element.
 *
 * The WebView's own hit test knows images and links but not media elements, so this small
 * listener fills that gap: a long press on a video or audio hands its real source back to the
 * app through the app's own scheme, which the browser intercepts before any navigation happens.
 * It also answers the desktop context menu, for sites that send one.
 */
object MediaScript {

    /** A link that points at a file rather than at a page. */
    fun isMediaFile(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return EXTENSIONS.any { path.endsWith(it) }
    }

    private val EXTENSIONS = listOf(
        ".mp4", ".webm", ".mkv", ".mov", ".m3u8", ".mpd",
        ".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac",
        ".pdf", ".zip", ".rar", ".7z", ".apk", ".exe",
        ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".epub"
    )

    val SCRIPT: String = """
(function(){
  if (window.__sbm) return;
  window.__sbm = 1;
  var timer = null, sx = 0, sy = 0;
  function mediaOf(el){
    while (el && el !== document.body) {
      if (el.tagName === 'VIDEO' || el.tagName === 'AUDIO') return el;
      el = el.parentElement;
    }
    return null;
  }
  function fire(el){
    var src = el.currentSrc || el.src || '';
    if (!src) {
      var s = el.querySelector ? el.querySelector('source') : null;
      if (s) src = s.src || '';
    }
    if (!src) return;
    var kind = el.tagName === 'AUDIO' ? 'audio' : 'video';
    try {
      location.href = 'soulbrowser://media?kind=' + kind + '&url=' + encodeURIComponent(src);
    } catch (e) {}
  }
  document.addEventListener('touchstart', function(e){
    var el = mediaOf(e.target);
    if (!el || !e.touches || !e.touches.length) return;
    sx = e.touches[0].clientX; sy = e.touches[0].clientY;
    if (timer) clearTimeout(timer);
    timer = setTimeout(function(){ fire(el); timer = null; }, 550);
  }, true);
  document.addEventListener('touchmove', function(e){
    if (!timer || !e.touches || !e.touches.length) return;
    if (Math.abs(e.touches[0].clientX - sx) > 12 || Math.abs(e.touches[0].clientY - sy) > 12) {
      clearTimeout(timer); timer = null;
    }
  }, true);
  document.addEventListener('touchend', function(){ if (timer) { clearTimeout(timer); timer = null; } }, true);
  document.addEventListener('contextmenu', function(e){
    var el = mediaOf(e.target);
    if (el) { e.preventDefault(); fire(el); }
  }, true);
})();
"""
}
