package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.security.UrlRiskAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * An in-app browser that Jarvis (or the user) can drive. All page access goes through a few
 * fixed JavaScript snippets: read the page, click element N, type into element N, scroll.
 * Safety rules live here too: only http(s) pages, no file/intent/javascript navigation,
 * no mixed content, and no typing into password/card/OTP fields.
 */
class BrowserController(context: Context) {

    private val appContext = context.applicationContext
    private var webView: WebView? = null
    private var lastSnapshot: PageSnapshot? = null

    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    // ------------------------------------------------------------------ view hosting

    /** Returns the single WebView, detached from any previous parent so Compose can host it. */
    fun obtainWebView(): WebView {
        val wv = webView ?: createWebView().also { webView = it }
        (wv.parent as? ViewGroup)?.removeView(wv)
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        val wv = WebView(appContext)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = true
            useWideViewPort = true
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                // Returning true cancels the navigation (intent:, file:, market:, javascript: ...).
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                _state.value = _state.value.copy(loading = true, url = url.orEmpty())
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                _state.value = _state.value.copy(
                    loading = false,
                    url = url.orEmpty(),
                    title = view?.title.orEmpty(),
                    canGoBack = view?.canGoBack() == true
                )
            }
        }
        return wv
    }

    // ------------------------------------------------------------------ visibility

    fun show() {
        _state.value = _state.value.copy(visible = true)
    }

    fun hide() {
        _state.value = _state.value.copy(visible = false, agentControlled = false)
    }

    fun setAgentControlled(active: Boolean) {
        _state.value = _state.value.copy(agentControlled = active)
    }

    /** Wipes cookies, cache, history and web storage so no login or tracking data is kept. */
    suspend fun clearBrowsingData() = withContext(Dispatchers.Main) {
        webView?.apply {
            stopLoading()
            clearCache(true)
            clearHistory()
            clearFormData()
        }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        lastSnapshot = null
        _state.value = BrowserState(visible = _state.value.visible)
    }

    // ------------------------------------------------------------------ actions

    sealed interface NavResult {
        data class Ok(val url: String, val title: String) : NavResult
        data class Blocked(val reason: String) : NavResult
        data object Timeout : NavResult
    }

    suspend fun open(rawUrl: String): NavResult {
        val risk = UrlRiskAnalyzer.analyze(rawUrl)
        if (risk.blocked) return NavResult.Blocked("not a normal http(s) address")
        withContext(Dispatchers.Main) {
            show()
            lastSnapshot = null
            _state.value = _state.value.copy(loading = true, url = risk.normalizedUrl)
            obtainWebViewIfNeeded().loadUrl(risk.normalizedUrl)
        }
        return awaitLoaded()
    }

    suspend fun back(): Boolean = withContext(Dispatchers.Main) {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            lastSnapshot = null
            _state.value = _state.value.copy(loading = true)
            wv.goBack()
            true
        } else {
            false
        }
    }.also { if (it) awaitLoaded() }

    suspend fun scroll(down: Boolean): Boolean {
        val dy = if (down) "1" else "-1"
        val r = evalString("(function(){window.scrollBy(0,$dy*Math.round(window.innerHeight*0.8));return 'ok';})()")
        return r == "ok"
    }

    /** Reads the visible text and numbers the clickable/typeable elements. */
    suspend fun snapshot(): PageSnapshot? {
        if (webView == null) return null
        // Give JS-heavy pages a moment to render before reading.
        delay(400)
        val raw = evalString(SNAPSHOT_JS) ?: return null
        return try {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("els")
            val els = ArrayList<PageElement>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val e = arr.getJSONObject(i)
                    els += PageElement(
                        index = e.optInt("i"),
                        tag = e.optString("t"),
                        type = e.optString("y"),
                        label = e.optString("l"),
                        sensitive = e.optBoolean("s"),
                        href = e.optString("h")
                    )
                }
            }
            PageSnapshot(o.optString("url"), o.optString("title"), o.optString("text"), els)
                .also { lastSnapshot = it }
        } catch (_: Exception) {
            null
        }
    }

    /** Element from the most recent [snapshot], or null if the index is unknown. */
    fun elementAt(index: Int): PageElement? = lastSnapshot?.elements?.firstOrNull { it.index == index }

    suspend fun click(index: Int): Boolean {
        val r = evalString(
            "(function(i){var e=document.querySelector('[data-jv=\"'+i+'\"]');if(!e)return 'notfound';" +
                "e.scrollIntoView({block:'center'});e.click();return 'ok';})($index)"
        )
        if (r == "ok") awaitLoaded(shortWait = true)
        return r == "ok"
    }

    suspend fun type(index: Int, text: String, submit: Boolean): Boolean {
        val el = elementAt(index)
        if (el == null || el.sensitive || !el.isTextInput) return false
        val js = "(function(i,t,s){var e=document.querySelector('[data-jv=\"'+i+'\"]');if(!e)return 'notfound';" +
            "e.focus();" +
            "if(e.tagName==='SELECT'){var ok=false;for(var k=0;k<e.options.length;k++){" +
            "if(e.options[k].text.toLowerCase().indexOf(t.toLowerCase())>=0){e.selectedIndex=k;ok=true;break;}}" +
            "e.dispatchEvent(new Event('change',{bubbles:true}));return ok?'ok':'nooption';}" +
            "var proto=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;" +
            "var d=Object.getOwnPropertyDescriptor(proto,'value');" +
            "if(d&&d.set){d.set.call(e,t);}else{e.value=t;}" +
            "e.dispatchEvent(new Event('input',{bubbles:true}));" +
            "e.dispatchEvent(new Event('change',{bubbles:true}));" +
            "if(s){var f=e.form;if(f){if(f.requestSubmit){f.requestSubmit();}else{f.submit();}}" +
            "else{e.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',keyCode:13,bubbles:true}));}}" +
            "return 'ok';})($index,${JSONObject.quote(text)},$submit)"
        val r = evalString(js)
        if (r == "ok" && submit) awaitLoaded(shortWait = true)
        return r == "ok"
    }

    // ------------------------------------------------------------------ internals

    private fun obtainWebViewIfNeeded(): WebView = webView ?: createWebView().also { webView = it }

    private suspend fun awaitLoaded(shortWait: Boolean = false): NavResult {
        // onPageStarted may not have fired yet right after loadUrl/click.
        delay(if (shortWait) 700 else 300)
        val done = withTimeoutOrNull(if (shortWait) 8_000L else 25_000L) {
            _state.first { !it.loading }
        }
        val s = _state.value
        return if (done == null) NavResult.Timeout else NavResult.Ok(s.url, s.title)
    }

    /** Runs JS on the main thread and returns the unwrapped string result (null on failure). */
    private suspend fun evalString(js: String): String? = withContext(Dispatchers.Main) {
        val wv = webView ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(js) { raw ->
                val value = try {
                    when (val parsed = JSONTokener(raw ?: "null").nextValue()) {
                        is String -> parsed
                        JSONObject.NULL -> null
                        else -> parsed.toString()
                    }
                } catch (_: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(value)
            }
        }
    }

    fun destroy() {
        webView?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        webView = null
    }

    private companion object {
        const val SNAPSHOT_JS = """
(function(){
 var sel='a[href],button,input,textarea,select,[role="button"],[role="link"],[onclick]';
 document.querySelectorAll('[data-jv]').forEach(function(e){e.removeAttribute('data-jv');});
 var nodes=document.querySelectorAll(sel),out=[],idx=0;
 function vis(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);
  return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';}
 for(var i=0;i<nodes.length&&out.length<60;i++){
  var e=nodes[i]; if(!vis(e))continue;
  var tag=e.tagName.toLowerCase(), type=(e.getAttribute('type')||'').toLowerCase();
  if(type==='hidden')continue;
  var label=(e.innerText||e.value||e.getAttribute('aria-label')||e.getAttribute('placeholder')||e.getAttribute('title')||e.getAttribute('alt')||'').replace(/\s+/g,' ').trim().slice(0,80);
  var ident=((e.name||'')+' '+(e.id||'')+' '+(e.getAttribute('autocomplete')||'')+' '+(e.getAttribute('placeholder')||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();
  var sensitive=(type==='password')||/pass|pwd|card|cc-|cvv|cvc|otp|\bpin\b|ssn|iban|routing|এটিএম|পাসওয়ার্ড|ওটিপি/.test(ident);
  e.setAttribute('data-jv',String(idx));
  out.push({i:idx,t:tag,y:type,l:label,s:sensitive,h:(tag==='a'?(e.href||''):'')});
  idx++;
 }
 var text=(document.body?document.body.innerText:'').replace(/\n{3,}/g,'\n\n').slice(0,3500);
 return JSON.stringify({url:location.href,title:document.title,text:text,els:out});
})()
"""
    }
}
