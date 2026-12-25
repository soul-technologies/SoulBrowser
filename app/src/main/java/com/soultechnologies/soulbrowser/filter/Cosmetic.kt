package com.soultechnologies.soulbrowser.filter

/**
 * The script that runs inside the page after it loads.
 *
 * Two jobs, both about not being noticed:
 *  - ad containers are emptied, not removed and not hidden, so the slot is still there in the
 *    DOM with its size, the way an unfilled ad slot looks;
 *  - the bait elements anti-adblock scripts look for (the classic "adsbox", "ad-banner" names)
 *    are created off-screen with a real size, so a page that checks for them sees an ad blocker
 *    that is not running.
 *
 * It also defines window.adsbygoogle so a page whose ad script we blocked does not throw.
 */
object Cosmetic {

    fun script(selectors: List<String>): String {
        val json = StringBuilder()
        json.append('[')
        for (i in selectors.indices) {
            if (i > 0) json.append(',')
            json.append('"')
            for (c in selectors[i]) {
                when (c) {
                    '"' -> json.append("\\\"")
                    '\\' -> json.append("\\\\")
                    '\n' -> json.append("\\n")
                    '\r' -> json.append("\\r")
                    '\t' -> json.append("\\t")
                    else -> if (c.code < 0x20) json.append("\\u").append(String.format("%04x", c.code)) else json.append(c)
                }
            }
            json.append('"')
        }
        json.append(']')
        return BODY.replace("__SB_SELECTORS__", json.toString())
    }

    private val BODY = """
(function(){
  try {
    window.__sbDone = 1;
    var sels = __SB_SELECTORS__;
    function scrub(el){
      if (!el || el.__sbScrubbed) return;
      el.__sbScrubbed = 1;
      var h = el.offsetHeight, w = el.offsetWidth;
      try { while (el.firstChild) el.removeChild(el.firstChild); } catch (e) {}
      try {
        if (h > 0 && h < 2000) el.style.minHeight = h + 'px';
        if (w > 0 && w < 2000) el.style.minWidth = w + 'px';
      } catch (e) {}
    }
    for (var i = 0; i < sels.length; i++) {
      try {
        var found = document.querySelectorAll(sels[i]);
        for (var j = 0; j < found.length; j++) scrub(found[j]);
      } catch (e) {}
    }
    var baitNames = ['adsbox','ad-banner','ad-banner-top','ad-placeholder','ad-slot','adsbygoogle','div-gpt-ad','adunit','sponsored-ad','ad_spot'];
    var holder = document.getElementById('__sb_bait_holder');
    if (!holder) {
      holder = document.createElement('div');
      holder.id = '__sb_bait_holder';
      holder.style.cssText = 'position:absolute;left:0;top:0;width:1px;height:1px;overflow:hidden;opacity:0.01;pointer-events:none;z-index:-1';
      (document.body || document.documentElement).appendChild(holder);
    }
    for (var k = 0; k < baitNames.length; k++) {
      var name = baitNames[k];
      try {
        if (document.getElementsByClassName(name).length === 0) {
          var bait = document.createElement('div');
          bait.className = name;
          bait.setAttribute('data-sb', '1');
          bait.style.cssText = 'position:absolute;left:0;top:0;width:300px;height:250px;opacity:0.01;pointer-events:none;z-index:-1';
          holder.appendChild(bait);
        }
      } catch (e) {}
    }
    if (!window.adsbygoogle) { window.adsbygoogle = []; }
    if (typeof window.adsbygoogle.push !== 'function') { window.adsbygoogle.push = function(){}; }
    if (!window.googletag) {
      window.googletag = {
        cmd: [], apiReady: true, pubadsReady: true,
        pubads: function(){ return { addEventListener: function(){}, refresh: function(){}, getSlots: function(){ return []; } }; },
        defineSlot: function(){ return { addService: function(){ return this; } }; },
        enableServices: function(){}, display: function(){}, destroySlots: function(){}
      };
    }
    if (!window.blockAdBlock) {
      window.blockAdBlock = { parse: function(){}, check: function(){ return false; }, clear: function(){} };
    }
    if (typeof window.canRunAds === 'undefined') { window.canRunAds = true; }
    if (typeof window.isAdBlockActive === 'undefined') { window.isAdBlockActive = false; }
    window.__soulbrowser = { active: true, at: Date.now() };
  } catch (e) {}
})();
"""
}
