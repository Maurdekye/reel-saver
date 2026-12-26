package io.github.maurdekye.reelsaver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** A visible, signed-out browser for pages that need Reddit's own JavaScript. */
final class RedditPage extends WebViewClient {
    private final WebView browser;
    private final Dialog dialog;
    private final TextView message;
    private final Consumer<String> ready;
    private final String script;
    private int originals;
    private int navigation;

    @SuppressLint("SetJavaScriptEnabled")
    RedditPage(Activity activity, String url, Consumer<String> ready) throws IOException {
        this.ready = ready;
        StringBuilder code = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("reddit-post.js"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) code.append(line).append('\n');
        }
        script = code.toString();
        dialog = new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setFitsSystemWindows(true);
        message = new TextView(activity);
        message.setPadding(32, 32, 32, 16);
        column.addView(message);
        browser = new WebView(activity);
        browser.setWebViewClient(this);
        WebSettings settings = browser.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setJavaScriptEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);
        column.addView(browser, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout buttons = new LinearLayout(activity);
        Button check = new Button(activity);
        check.setText("Check post");
        check.setOnClickListener(v -> checkPost());
        buttons.addView(check);
        Button cancel = new Button(activity);
        cancel.setText("Cancel");
        cancel.setOnClickListener(v -> dialog.cancel());
        buttons.addView(cancel);
        column.addView(buttons);
        dialog.setContentView(column);
        dialog.setOnCancelListener(d -> StatusBus.post("Reddit download canceled."));
        dialog.setOnDismissListener(d -> {
            browser.stopLoading();
            column.removeView(browser);
            browser.destroy();
            CookieManager.getInstance().removeAllCookies(null);
        });
        dialog.show();
        CookieManager.getInstance().removeAllCookies(ignored -> {
            if (dialog.isShowing()) browser.loadUrl(url);
        });
    }

    void dismiss() {
        dialog.dismiss();
    }

    @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
        navigation++;
        message.setText("Opening public Reddit post\u2026");
    }

    @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        if (!request.isForMainFrame()) return !"https".equals(request.getUrl().getScheme());
        if (allowed(request.getUrl().toString())) return false;
        fail("Reddit redirected away from the public post. Sign-in and external links aren't supported.");
        return true;
    }

    private static boolean allowed(String url) {
        try {
            return url != null && Reddit.isPost(URI.create(url));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                              WebResourceResponse response) {
        if (request.isForMainFrame()) fail("Reddit denied access or the post is unavailable (HTTP "
                + response.getStatusCode() + ").");
    }

    @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        if (request.isForMainFrame()) fail("Couldn't load this Reddit post. Check your connection.");
    }

    @Override public void onPageFinished(WebView view, String url) {
        if (dialog.isShowing() && url.equals(view.getUrl())) checkPost();
    }

    private void checkPost() {
        if (!allowed(browser.getUrl())) {
            fail("This link didn't open a public Reddit post.");
            return;
        }
        int current = navigation;
        browser.evaluateJavascript(script, result -> {
            if (!dialog.isShowing() || current != navigation) return;
            try {
                Object value = result == null ? null : new JSONTokener(result).nextValue();
                if (value instanceof String) {
                    handleResult((String) value);
                } else {
                    message.setText("If Reddit asks for verification, complete it here and tap Check post. "
                            + "Private, removed and login-only posts can't be saved.");
                }
            } catch (JSONException | IllegalArgumentException e) {
                fail("Couldn't read the Reddit video.");
            }
        });
    }

    private void handleResult(String result) {
        switch (result) {
            case "empty": fail("This Reddit post has no video."); return;
            case "external": fail("This video isn't hosted on Reddit."); return;
            case "unavailable": fail("This Reddit post was removed or is unavailable."); return;
            case "unsupported": fail("Couldn't find a public Reddit video in this post."); return;
        }
        URI uri = URI.create(result);
        String id = Reddit.videoId(uri);
        if (id != null) {
            dismiss();
            ready.accept("https://v.redd.it/" + id);
        } else if (Reddit.isPost(uri) && originals++ < 3) {
            browser.loadUrl("https://www.reddit.com" + uri.getRawPath());
        } else {
            fail("Couldn't open the original Reddit post.");
        }
    }

    private void fail(String reason) {
        if (!dialog.isShowing()) return;
        dismiss();
        StatusBus.post(reason);
    }
}
