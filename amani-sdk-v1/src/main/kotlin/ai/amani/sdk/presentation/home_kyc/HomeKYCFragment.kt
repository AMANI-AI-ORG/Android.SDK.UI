package ai.amani.sdk.presentation.home_kyc

import ai.amani.amani_sdk.R
import ai.amani.amani_sdk.databinding.FragmentHomeKycBinding
import ai.amani.sdk.Amani
import ai.amani.sdk.extentions.customizeToolBar
import ai.amani.sdk.extentions.debugToast
import ai.amani.sdk.extentions.hide
import ai.amani.sdk.extentions.logUploadResult
import ai.amani.sdk.extentions.navigateSafely
import ai.amani.sdk.extentions.parcelable
import ai.amani.sdk.extentions.remove
import ai.amani.sdk.extentions.safeContext
import ai.amani.sdk.extentions.show
import ai.amani.sdk.extentions.showAmaniLogo
import ai.amani.sdk.model.ConfigModel
import ai.amani.sdk.model.FeatureConfig
import ai.amani.sdk.model.HomeKYCResultModel
import ai.amani.sdk.presentation.common.document_picker.DocumentPickerLauncher
import ai.amani.sdk.presentation.common.document_picker.DocumentSourceDialog
import ai.amani.sdk.presentation.common.document_picker.showNoPickerMessage
import ai.amani.sdk.presentation.common.document_picker.showPickedDocumentError
import ai.amani.sdk.presentation.physical_contract_screen.GenericDocumentFlow
import ai.amani.sdk.model.KYCResult
import ai.amani.sdk.model.NFCScanScreenModel
import ai.amani.sdk.model.RegisterConfig
import ai.amani.sdk.model.SelectDocumentTypeModel
import ai.amani.sdk.model.customer.Rule
import ai.amani.sdk.presentation.AmaniMainActivity
import ai.amani.sdk.presentation_v2.speech_verify.SpeechVerifierAvailability
import ai.amani.sdk.presentation.common.NavigationCommands
import ai.amani.sdk.presentation.home_kyc.adapter.KYCAdapter
import ai.amani.sdk.utils.AmaniDocumentTypes
import ai.amani.sdk.utils.AppConstant
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.toColorInt
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.content.res.ResourcesCompat
import datamanager.model.config.ResGetConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * @Author: zekiamani
 * @Date: 5.09.2022
 */
class HomeKYCFragment : Fragment(), KYCAdapter.IKYCListener {

    private var _binding: FragmentHomeKycBinding? = null
    private val binding get() = _binding!!
    private var mAdapter: KYCAdapter? = null
    private val viewModel: HomeKYCViewModel by activityViewModels { HomeKYCViewModel.Factory }

    /** Type of the document whose picker is open, kept for its upload. */
    private var pickedDocumentType: String? = null

    /**
     * Picker for the documents whose `documentSource` is not the camera. Registered eagerly
     * because activity result launchers cannot be registered once the fragment is started.
     */
    private val documentPickerLauncher = DocumentPickerLauncher(
        fragment = this,
        onUnavailable = { onNoDocumentPicker() }
    ) { uri ->
        onDocumentPicked(uri)
    }

    /** No app can pick the document: it is photographed instead, and the user is told why. */
    private fun onNoDocumentPicker() {
        val docType = pickedDocumentType
        pickedDocumentType = null
        if (viewModel.getVersion()?.type != docType) {
            Timber.e("No picker for a document that is no longer current, nothing to capture")
            return
        }
        navigateToPhysicalContract()
        showNoPickerMessage()
    }

    /** Uploads the file picked from storage, or does nothing when the picker was left empty. */
    private fun onDocumentPicked(uri: android.net.Uri?) {
        val docType = pickedDocumentType
        pickedDocumentType = null

        if (uri == null || docType == null) {
            Timber.d("No document is picked from storage")
            return
        }

        viewModel.uploadDocument(
            activity = requireActivity(),
            docType = docType,
            genericDocumentFlow = GenericDocumentFlow.DataFromGallery(arrayListOf(uri)),
            onCompleted = { documentUploadResult ->
                logUploadResult(documentUploadResult, docType)
                // A throwable means the picked file could not be read and nothing was uploaded.
                documentUploadResult.throwable?.let { showPickedDocumentError(it) }
            }
        )
    }

    /**
     * Takes the route of the source chosen in the dialog of an `optional` document: a picker
     * opens straight away, the camera opens the capture screen.
     *
     * A picker only needs the type the dialog echoes back, so it opens even when the cached
     * version was lost while the dialog was up; the capture screen needs that version.
     */
    private fun onDocumentSourceChosen(route: ScreenRoutes, versionType: String?) {
        if (route is ScreenRoutes.DocumentPickerScreen) {
            pickedDocumentType = versionType
            documentPickerLauncher.launch(route.source)
            return
        }

        if (viewModel.getVersion()?.type != versionType) {
            Timber.e("Chosen document source does not match the current document, ignored")
            return
        }
        navigateToPhysicalContract()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_home_kyc, container, false)
        _binding = FragmentHomeKycBinding.bind(view)
        getIntent()
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel.loginSDK(activity = requireActivity())

        backPressListener()

        observe()

        DocumentSourceDialog.setOnSourceChosen(this, ::onDocumentSourceChosen)

        findNavController().currentBackStackEntry?.savedStateHandle?.getLiveData<HomeKYCResultModel>(
            "type"
        )?.observe(viewLifecycleOwner) {

                findNavController().currentBackStackEntry?.savedStateHandle?.remove<HomeKYCResultModel>(
                    "type"
                )

                when (it.docID) {
                    AmaniDocumentTypes.IDENTIFICATION, AmaniDocumentTypes.PASSPORT,
                    AmaniDocumentTypes.DRIVING_LICENSE -> {

                        //Uploading the ID as alone, single.
                        //Do not forget to configure it back as true if you want to make upload
                        // request ID plus NFC together
                        Amani.sharedInstance().IDCapture().withNFC(false)

                        viewModel.uploadID(
                            requireActivity(),
                            it.docType,
                            onCompleted = { uploadResultModel ->

                                logUploadResult(uploadResultModel, it.docType)

                            }
                        )
                    }

                    AmaniDocumentTypes.SELFIE -> {

                        viewModel.uploadSelfie(
                            requireActivity(),
                            it.docType,
                            it.selfieType,
                            onCompleted = { uploadResultModel ->

                                logUploadResult(uploadResultModel, it.docType)

                            }
                        )
                    }

                    AmaniDocumentTypes.NFC -> {

                        if (it.nfcOnly) {
                            // This section is providing OnlyNFC section
                            Timber.e("%s: uploading only NFC without ID", it.docType)

                            viewModel.uploadNFCOnly(
                                requireActivity(),
                                it.docType,
                                onCompleted = { uploadResultModel ->

                                    logUploadResult(uploadResultModel, it.docType)

                                }
                            )

                        } else {
                            // This section is providing NFC + ID together
                            Timber.e("%s: uploading NFC && ID together", it.docType)

                            // Enabling withNFC, will be handle to upload NFC and IDCapture data
                            // in one req
                            Amani.sharedInstance().IDCapture().withNFC(true)

                            viewModel.uploadID(
                                requireActivity(),
                                it.docType,
                                onCompleted = { uploadResultModel ->

                                    logUploadResult(uploadResultModel, it.docType)

                                }
                            )
                        }
                    }

                    AmaniDocumentTypes.SIGNATURE -> {
                        viewModel.uploadSignature { signatureUploadResult ->
                            logUploadResult(
                                signatureUploadResult,
                                AmaniDocumentTypes.SIGNATURE
                            )
                        }
                    }

                    AmaniDocumentTypes.PHYSICAL_CONTRACT -> {
                        viewModel.uploadDocument(
                            activity = requireActivity(),
                            docType = it.docType,
                            genericDocumentFlow = it.genericDocumentFlow,
                            onCompleted = { documentUploadResult ->
                                logUploadResult(
                                    documentUploadResult,
                                    AmaniDocumentTypes.PHYSICAL_CONTRACT
                                )
                                documentUploadResult.throwable?.let { error ->
                                    showPickedDocumentError(error)
                                }
                            }
                        )
                    }

                    else -> {
                        viewModel.uploadDocument(
                            activity = requireActivity(),
                            docType = it.docType,
                            genericDocumentFlow = it.genericDocumentFlow,
                            onCompleted = { documentUploadResult ->
                                logUploadResult(
                                    documentUploadResult,
                                    AmaniDocumentTypes.PHYSICAL_CONTRACT
                                )
                                documentUploadResult.throwable?.let { error ->
                                    showPickedDocumentError(error)
                                }
                            }
                        )
                    }
                }
            }
    }

    override fun onResume() {
        super.onResume()
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            AmaniMainActivity.hideSelectButton()
            viewModel.listenAmaniEvents()
            // Back from the approved screen after a skip: offer the skip button again.
            viewModel.refreshSkipOptional()
        }
    }

    private fun getIntent() {
        val extras = requireActivity().intent.extras
        extras?.let {
            val config = it.parcelable<RegisterConfig>(AppConstant.REGISTER_CONFIG)
            val featureConfig = it.parcelable<FeatureConfig>(AppConstant.FEATURE_CONFIG)
            viewModel.setConfigModels(
                registerConfig = config,
                featureConfig = featureConfig
            )
        }
    }

    private fun backPressListener() {
        requireActivity().onBackPressedDispatcher
            .addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val intent = Intent()
                    // APPROVED when only optional steps are left undone, INCOMPLETE otherwise.
                    intent.putExtra(AppConstant.KYC_RESULT, CachingHomeKYC.exitResult())
                    requireActivity().setResult(Activity.RESULT_OK, intent)
                    requireActivity().finish()
                }
            })
    }

    private fun observe() {
        viewModel.uiState.observe(viewLifecycleOwner) {
            when (it) {
                is HomeKYCState.Loading -> {
                    binding.progressLoaderCentered.show()
                    binding.imageViewPoweredByAmani.remove()
                }
                is HomeKYCState.Loaded -> {
                    binding.progressLoaderCentered.hide()
                    if (viewModel.shouldShowTermsDialog()) {
                        showTermsAndConditionsDialog(it.docList)
                    } else {
                        setCustomUI(it.docList)
                    }
                }

                is HomeKYCState.Error -> {
                    binding.progressLoaderCentered.hide()
                }
            }
        }

        viewModel.showSkipOptional.observe(viewLifecycleOwner) { show ->
            binding.skipOptionalStepsBtn.visibility = if (show) View.VISIBLE else View.GONE
        }

        viewModel.logicEvent.observe(viewLifecycleOwner) {
            Timber.i("Logic event $it is triggered")
            when (it) {
                is HomeKYCLogicEvent.Refresh -> {
                    debugToast("Refresh triggered")
                    viewLifecycleOwner.lifecycleScope.launch {
                        mAdapter?.updateDocumentList(it.documentList)
                    }
                }

                is HomeKYCLogicEvent.Finish.ProfileApproved -> {
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                        Timber.d("Profile is APPROVED")
                        findNavController().clearBackStack(R.id.homeKYCFragment)
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToCongratulationsFragment(
                                ConfigModel(
                                    viewModel.getVersion(),
                                    viewModel.getAppConfig()!!.generalConfigs
                                )
                            )
                        findNavController().navigateSafely(action)
                    }
                }

                is HomeKYCLogicEvent.Finish.ProfileApprovedBySkip -> {
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                        Timber.d("Profile is APPROVED, optional steps skipped")
                        // The steps screen is kept below: back on the approved screen returns to it.
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToCongratulationsFragmentKeepSteps(
                                ConfigModel(
                                    viewModel.getVersion(),
                                    viewModel.getAppConfig()!!.generalConfigs
                                ),
                                canReturnToSteps = true
                            )
                        viewModel.consumeLogicEvent()
                        findNavController().navigateSafely(action)
                    }
                }

                is HomeKYCLogicEvent.Finish.OnError -> {
                    Timber.d("Login is failed, httpErrorCode: ${it.errorCode}")
                    val returnIntent = Intent()
                    returnIntent.putExtra(
                        AppConstant.KYC_RESULT,
                        KYCResult(
                            errorCode = it.errorCode
                        )
                    )
                    requireActivity().setResult(Activity.RESULT_OK, returnIntent)
                    requireActivity().finish()
                    Timber.d("KYC activity is finished")
                }

                is HomeKYCLogicEvent.Finish.OnException -> {

                    Timber.d("Login is failed due to exception: ${it.exception}")

                    val returnIntent = Intent()
                    returnIntent.putExtra(
                        AppConstant.KYC_RESULT,
                        KYCResult(
                            generalException = it.exception
                        )
                    )
                    requireActivity().setResult(Activity.RESULT_OK, returnIntent)
                    requireActivity().finish()
                    Timber.d("KYC activity is finished")
                }

                else -> {}
            }
        }

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            viewModel.navigateTo.collect {
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                    if (it is NavigationCommands.NavigateDirections) {
                        findNavController().navigateSafely(it.direction)
                    }
                }
            }
        }
    }

    private fun setCustomUI(data: ArrayList<Rule>) {

        val appConfig = viewModel.getAppConfig()

        appConfig?.let { appConfig ->
            renderRecyclerView(docList = data, appConfig = appConfig)

            setFlag(data)

            customizeToolBar(
                appConfig.generalConfigs?.topBarBackground,
                appConfig.generalConfigs?.topBarFontColor,
                appConfig.generalConfigs?.topBarFontColor,
                appConfig.generalConfigs?.mainTitleText
            )

            binding.imageViewPoweredByAmani.setColorFilter("#909090".toColorInt())
            binding.imageViewPoweredByAmani.showAmaniLogo(appConfig.generalConfigs)

            binding.uploadDocumentDescription.let { uploadDocumentDesc ->
                uploadDocumentDesc.text =
                    viewModel.getAppConfig()?.generalConfigs?.mainDescriptionText
                uploadDocumentDesc.setTextColor(
                        viewModel.getAppConfig()!!.generalConfigs?.appFontColor!!.toColorInt()
                    )
            }

            binding.parentLayout.setBackgroundColor(
                viewModel.getAppConfig()!!.generalConfigs?.appBackground!!.toColorInt()
            )

            styleSkipOptionalButton(appConfig)

            binding.parentLayout.show()
        }
    }

    /**
     * The skip button ends the KYC while optional steps remain. Its text is the dashboard's
     * buttonTextOptionalSteps, else the general continueText; styled as the primary button.
     */
    private fun styleSkipOptionalButton(appConfig: ResGetConfig) {
        val gc = appConfig.generalConfigs ?: return
        binding.skipOptionalStepsBtn.setBackgroundDrawable(
            ResourcesCompat.getDrawable(resources, R.drawable.custom_btn, null),
            gc.primaryButtonBackgroundColor,
            4, gc.primaryButtonBackgroundColor,
            0f, null,
            true, gc.buttonRadiusAndroid
        )
        binding.skipOptionalStepsBtn.setTextProperty(
            gc.buttonTextOptionalSteps?.takeIf { it.isNotBlank() }
                // A config read from JSON can carry null despite the non-null type.
                ?: gc.continueText?.takeIf { it.isNotBlank() }
                ?: getString(R.string.continue_text),
            gc.primaryButtonTextColor
        )
        binding.skipOptionalStepsBtn.setOnClickListener { viewModel.onSkipOptionalSteps() }
    }

    private fun renderRecyclerView(docList: ArrayList<Rule>, appConfig: ResGetConfig) {
        binding.recyclerView.layoutManager = LinearLayoutManager(
            requireActivity(),
            RecyclerView.VERTICAL,
            false
        )
        binding.recyclerView.itemAnimator = DefaultItemAnimator()
        binding.recyclerView.isNestedScrollingEnabled = false


        safeContext { context ->
            mAdapter = KYCAdapter(
                dataList = docList,
                appConfig = appConfig,
                listener = this,
                context = context
            )
        }

        binding.recyclerView.adapter = mAdapter
    }

    override fun onOnItemSelected(version: Rule, adapterPosition: Int) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            viewModel.navigateScreen(version, adapterPosition) {
                when (it) {
                    ScreenRoutes.SelfieCaptureScreen -> {
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToSelfieCaptureFragment(
                                ConfigModel(
                                    version = viewModel.getVersion(),
                                    generalConfigs = viewModel.getAppConfig()!!.generalConfigs,
                                    featureConfig = viewModel.featureConfigModel()
                                )
                            )

                        findNavController().navigateSafely(action)
                    }

                    ScreenRoutes.IDFrontSideScreen -> {
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToIDCaptureFrontSideFrag(
                                dataModel = ConfigModel(
                                    viewModel.getVersion(),
                                    viewModel.getAppConfig()!!.generalConfigs
                                )
                            )
                        findNavController().navigateSafely(action)
                    }

                    ScreenRoutes.SelectDocumentTypeScreen -> {
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToSelectDocumentTypeFragment(
                                SelectDocumentTypeModel(
                                    versionList = viewModel.getVersionList()!!,
                                    generalConfigs = viewModel.getAppConfig(),
                                    currentVersionID = version.id!!,
                                    featureConfig = viewModel.featureConfigModel()
                                )
                            )
                        findNavController().navigateSafely(action)
                    }

                    ScreenRoutes.NFCScanScreen -> {

                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToNFCScanFragment(
                                NFCScanScreenModel(
                                    ConfigModel(
                                        viewModel.getVersion(),
                                        viewModel.getAppConfig()!!.generalConfigs
                                    ),

                                    viewModel.getMRZModel()!!,
                                    nfcOnly = true
                                )
                            )
                        findNavController().navigateSafely(action)

                    }

                    ScreenRoutes.SignatureScreen -> {

                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToSignatureFragment(
                                configModel = ConfigModel(
                                    version = viewModel.getVersion(),
                                    generalConfigs = viewModel.getAppConfig()!!.generalConfigs
                                )
                            )

                        findNavController().navigateSafely(action)

                    }

                    ScreenRoutes.DocumentInfoScreen -> {
                        findNavController().navigateSafely(
                            directions = HomeKYCFragmentDirections
                                .actionHomeKYCFragmentToDocumentInfoFragment(
                                    dataModel = ConfigModel(
                                        version = viewModel.getVersion(),
                                        generalConfigs = viewModel.getAppConfig()!!.generalConfigs
                                    )
                                )
                        )
                    }

                    is ScreenRoutes.DocumentPickerScreen -> {
                        // The document is picked from storage, so no capture screen is opened:
                        // the picked file is uploaded from here.
                        pickedDocumentType = viewModel.getVersion()?.type
                        documentPickerLauncher.launch(it.source)
                    }

                    ScreenRoutes.DocumentSourceDialog -> {
                        // The user chooses the source; the choice comes back through
                        // onDocumentSourceChosen.
                        DocumentSourceDialog.show(
                            host = this@HomeKYCFragment,
                            version = viewModel.getVersion(),
                            generalConfigs = viewModel.getAppConfig()?.generalConfigs
                        )
                    }

                    ScreenRoutes.PhysicalContractScreen -> navigateToPhysicalContract()

                    ScreenRoutes.SpeechVerifierScreen -> {
                        // Optional-module guard: a flow with an ST step but no
                        // AmaniSpeechVerifier on the classpath fails here with a clear,
                        // actionable message (before navigating into a dead screen).
                        SpeechVerifierAvailability.requirePresent()
                        val action =
                            HomeKYCFragmentDirections.actionHomeKYCFragmentToSpeechVerifierHostFragment(
                                dataModel = ConfigModel(
                                    version = viewModel.getVersion(),
                                    generalConfigs = viewModel.getAppConfig()!!.generalConfigs
                                )
                            )
                        findNavController().navigateSafely(action)
                    }

                    else -> {}
                }
            }
        }
    }

    private fun navigateToPhysicalContract() {
        findNavController().navigateSafely(
            directions = HomeKYCFragmentDirections
                .actionHomeKYCFragmentToPhysicalContractFragment(
                    dataModel = ConfigModel(
                        version = viewModel.getVersion(),
                        generalConfigs = viewModel.getAppConfig()!!.generalConfigs
                    )
                )
        )
    }

    //TODO Setting flag and all steps completed case will be handled by viewModel
    private fun setFlag(docList: List<Rule>) {
        var count = 0
        var flags = 0

        for (r in docList) {
            if ((r.status == AppConstant.STATUS_APPROVED || r.status
                        == AppConstant.STATUS_PENDING_REVIEW) && r.phase == 0) {
                flags++
            }
            if (r.status == AppConstant.STATUS_APPROVED || r.status
                == AppConstant.STATUS_PENDING_REVIEW) {
                count++
            }
        }
        mAdapter?.setFlags(flags)
    }

    private fun showTermsAndConditionsDialog(docList: ArrayList<Rule>) {
        val config = viewModel.getTermsAndConditionsConfig()
        val dialog = TermsAndConditionsDialog.newInstance(config)
        dialog.setOnTermsAcceptedListener { accepted ->
            if (accepted) viewModel.onTermsAccepted() else viewModel.onTermsDeclined()
            setCustomUI(docList)
        }
        dialog.show(childFragmentManager, TermsAndConditionsDialog.TAG)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
