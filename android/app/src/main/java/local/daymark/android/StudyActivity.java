package local.daymark.android;

import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** 打开电脑上的同网自习室。这里不提供任何原生接口。 */
public class StudyActivity extends WebScreen {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri home = getIntent().getData();
        if (home == null || !Lan.isStudyUrl(home)) {
            finish();
            return;
        }
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("http".equals(uri.getScheme()) && home.getAuthority().equals(uri.getAuthority())) return false;
                openExternal(uri);
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                toast("连不上自习室。请确认手机和电脑在同一 Wi-Fi，且电脑上的自习室已打开。");
                finish();
            }
        });
        web.loadUrl(home.toString());
    }

    @Override
    void goBack() {
        finish();
    }
}
