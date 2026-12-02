package tv.carateen.app

/** Scripts injectés dans la page de Carateen.tv (repris de la version iOS). */
object Scripts {
    const val READY = "!!document.getElementById('allShowsGrid')"

    /** Cartes de programmes de l'accueil, cumulées dans window.__csCards (le site n'affiche que les cartes visibles). */
    val CARDS = """
    (function () {
      var store = window.__csCards = window.__csCards || {};
      var progRx = /\/watch\/(sp\/)?\d+\/?$/i;
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }
      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (!h || h.indexOf(location.origin) !== 0 || !progRx.test(h.split(/[?#]/)[0])) return;
        var el = a.querySelector('.line-clamp-2');
        var t = clean(el && el.textContent);
        if (!t) { var im = a.querySelector('img[alt]'); t = clean(im && im.getAttribute('alt')); }
        if (!t) t = clean(a.getAttribute('title') || a.getAttribute('aria-label'));
        var p = '';
        var img = a.querySelector('img.show-card-bg') || a.querySelector('img:not([src*="logo"])');
        if (img) {
          var v = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || '';
          if (!v) {
            var ss = img.getAttribute('srcset') || '';
            if (ss) v = ss.split(',')[0].trim().split(/\s+/)[0];
          }
          if (v && v.indexOf('data:') !== 0) {
            try { p = new URL(v, location.href).href; } catch (e) {}
          }
        }
        var cat = '';
        a.querySelectorAll('.show-card-collapsable-optional small').forEach(function (s) {
          var x = clean(s.textContent);
          if (x && x !== '•') cat += (cat ? ' • ' : '') + x;
        });
        var n = 0;
        a.querySelectorAll('small').forEach(function (s) {
          var m = clean(s.textContent).match(/^(\d+)\s*حلقة/);
          if (m && !n) n = parseInt(m[1], 10);
        });
        var c = store[h] || (store[h] = { title: '', href: h, poster: '', category: '', episodeCount: 0 });
        if (!c.title && t) c.title = t;
        if (!c.poster && p) c.poster = p;
        if (!c.category && cat) c.category = cat;
        if (!c.episodeCount && n) c.episodeCount = n;
      });
      var out = [];
      for (var k in store) { if (store[k].title) out.push(store[k]); }
      return JSON.stringify(out);
    })()
    """.trimIndent()

    /** Clique sur « إظهار جميع الأعمال » s'il est présent. */
    const val LOAD_ALL = """
    (function () {
      var b = document.getElementById('loadAllButton');
      if (b) { b.click(); return 1; }
      return 0;
    })()
    """

    /** Épisodes d'une page de série : liens /watch/sp/<série>/<épisode>. */
    val EPISODES = """
    (function () {
      var seen = {}, out = [];
      var rx = /\/watch\/(?:sp\/)?(\d+)\/(\d+)/;
      var cur = (location.pathname.match(/\/watch\/(?:sp\/)?(\d+)/) || [])[1];
      function clean(t) { return (t || '').replace(/\s+/g, ' ').trim(); }
      document.querySelectorAll('a[href]').forEach(function (a) {
        var h = a.href;
        if (h.indexOf(location.origin) !== 0 || seen[h]) return;
        var m = h.match(rx);
        if (!m || m[1] !== cur) return;
        var t = '';
        var els = a.querySelectorAll('small,span,p,h1,h2,h3,h4,h5,h6');
        for (var i = 0; i < els.length; i++) {
          var x = clean(els[i].textContent);
          if (/حلقة|episode/i.test(x)) { t = x; break; }
        }
        if (!t) t = clean(a.textContent);
        if (!t) return;
        seen[h] = 1;
        out.push({ title: t, href: h });
      });
      return JSON.stringify(out);
    })()
    """.trimIndent()

    /** Page d'épisode : déclenche la lecture pour que le lecteur du site demande le flux vidéo. */
    val AUTOPLAY = """
    (function () {
      if (window.__cs) return; window.__cs = true;
      function click(el) {
        if (!el) return;
        try {
          var r = el.getBoundingClientRect();
          var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
          ['pointerdown', 'mousedown', 'mouseup', 'click'].forEach(function (ev) {
            el.dispatchEvent(new MouseEvent(ev, { bubbles: true, cancelable: true, clientX: cx, clientY: cy }));
          });
          if (typeof el.click === 'function') el.click();
        } catch (e) {}
      }
      var clickedVideo = false;
      setInterval(function () {
        document.querySelectorAll('video').forEach(function (v) {
          if (!clickedVideo) { clickedVideo = true; click(v); }
          if (v.paused) { v.muted = true; var p = v.play(); if (p && p.catch) p.catch(function () {}); }
        });
        var sel = ['.vjs-big-play-button', '.jw-icon-display', '.plyr__control--overlaid',
          '[aria-label*="Play" i]', '[title*="Play" i]', '.play-button', '.btn-play', '.play', '#play',
          'button[class*="play" i]', 'div[class*="play" i]'];
        document.querySelectorAll(sel.join(',')).forEach(function (b) {
          if (!b.dataset.__csClicked) { b.dataset.__csClicked = '1'; click(b); }
        });
      }, 600);
    })();
    """.trimIndent()
}
