package era.ui.supervisions

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import era.R
import era.databinding.FragmentSupervisionsBinding
import era.utils.AnimationUtils
import era.utils.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fragment that displays a WebView for supervision monitoring.
 * Automatically logs in using saved credentials from SharedPreferences.
 * Includes retry logic for connection failures.
 */
class SupervisionsFragment : Fragment() {
    private var _binding: FragmentSupervisionsBinding? = null
    private var isRetrying = false
    private var retryJob: Job? = null
    private val sharedViewModel: SharedViewModel by activityViewModels()
    private val binding get() = _binding!!

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSupervisionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Setup button to go to settings
        binding.btnGoToSettings.setOnClickListener {
            findNavController().navigate(R.id.nav_supervisions_settings)
        }

        // Observe clear trigger from settings
        sharedViewModel.clearTrigger.observe(viewLifecycleOwner) { shouldClear ->
            if (shouldClear == true) {
                clearConnection()
                sharedViewModel.clearTrigger.value = false
            }
        }

        // Load supervisions configuration
        loadSupervisions()

        // Animate empty state if visible
        if (binding.emptyStateContainer.visibility == View.VISIBLE) {
            AnimationUtils.fadeUp(binding.emptyStateContainer, delay = 100)
        }
    }

    /**
     * Stops the WebView connection and resets the UI to the empty state.
     * Cancels any pending retry coroutine.
     */
    private fun clearConnection() {
        retryJob?.cancel()
        retryJob = null
        isRetrying = false
        binding.webview.stopLoading()
        binding.webview.loadUrl("about:blank")
        binding.webview.visibility = View.GONE
        binding.emptyStateContainer.visibility = View.VISIBLE
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun loadSupervisions() {
        // Getting saved values for URL, User and Password
        val sharedPref = requireActivity().getSharedPreferences(
            AppConstants.SUPERVISIONS_SETTINGS,
            Context.MODE_PRIVATE
        )
        val savedUrl = sharedPref.getString(AppConstants.SUPERVISIONS_URL, "") ?: ""
        val savedUser = sharedPref.getString(AppConstants.SUPERVISIONS_USER, "") ?: ""
        val savedPassword = sharedPref.getString(AppConstants.SUPERVISIONS_PASSWORD, "") ?: ""

        // Check if URL is configured
        if (savedUrl.isEmpty()) {
            binding.webview.visibility = View.GONE
            binding.emptyStateContainer.visibility = View.VISIBLE
            return
        }

        binding.webview.visibility = View.VISIBLE
        binding.emptyStateContainer.visibility = View.GONE

        val myWebView: WebView = binding.webview

        // Setting up the webview
        val webSettings: WebSettings = myWebView.settings
        webSettings.javaScriptEnabled = true
        webSettings.useWideViewPort = true
        webSettings.loadWithOverviewMode = true
        webSettings.domStorageEnabled = true

        myWebView.webViewClient = object : WebViewClient() {
            // JavaScript script for automated User and password input
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)

                // Auto-login if credentials are provided
                if (savedUser.isNotEmpty() && savedPassword.isNotEmpty()) {
                    myWebView.visibility = View.INVISIBLE
                    val js = """
                        (function() {
                            var usernameField = document.getElementById('username');
                            var passwordField = document.getElementById('password');
                            var loginBtn = document.getElementById('btn');
                            
                            if (usernameField && passwordField) {
                                usernameField.value = '$savedUser';
                                passwordField.value = '$savedPassword';
                                if (loginBtn) loginBtn.click();
                            }
                        })();
                    """.trimIndent()
                    view?.evaluateJavascript(js, null)
                    myWebView.visibility = View.VISIBLE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && !isRetrying) {
                    retryConnection(savedUrl, myWebView)
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame == true && !isRetrying) {
                    retryConnection(savedUrl, myWebView)
                }
            }
        }

        // Format URL if needed
        val formattedUrl = formatUrl(savedUrl)
        myWebView.loadUrl(formattedUrl)
    }

    /**
     * Formats the URL to ensure it has a proper scheme.
     */
    private fun formatUrl(url: String): String {
        return if (!url.startsWith("http://") && !url.startsWith("https://")) {
            "http://$url"
        } else {
            url
        }
    }

    /**
     * Checks if there is a connection to the website.
     */
    private fun canConnectToWebsite(urlString: String): Boolean {
        val formattedUrl = formatUrl(urlString)
        return try {
            val url = URL(formattedUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 2000
            connection.readTimeout = 2000
            connection.requestMethod = "HEAD"
            connection.connect()
            connection.responseCode in 200..399
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Retries connection every 5 seconds until successful.
     */
    private fun retryConnection(url: String, webView: WebView) {
        isRetrying = true
        retryJob = CoroutineScope(Dispatchers.IO).launch {
            while (true) {
                if (canConnectToWebsite(url)) {
                    withContext(Dispatchers.Main) {
                        webView.loadUrl(formatUrl(url))
                    }
                    break
                } else {
                    delay(5000)
                }
            }
            isRetrying = false
        }
    }

    override fun onResume() {
        super.onResume()
        // Reload when returning from settings (in case URL was configured)
        loadSupervisions()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}