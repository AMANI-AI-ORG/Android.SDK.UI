package ai.amani.sdk.presentation.selfie

import ai.amani.amani_sdk.R
import ai.amani.amani_sdk.databinding.FragmentSelfieCaptureBinding
import ai.amani.sdk.Amani
import ai.amani.sdk.data.manager.UiVoiceKey
import ai.amani.sdk.data.manager.VoiceAssistantSDKManager
import ai.amani.sdk.extentions.*
import ai.amani.sdk.interfaces.IFragmentCallBack
import ai.amani.sdk.model.PreviewScreenModel
import ai.amani.sdk.modules.selfie.pose_estimation.observable.OnFailurePoseEstimation
import ai.amani.sdk.modules.selfie.pose_estimation.observable.PoseEstimationGuidance
import ai.amani.sdk.modules.selfie.pose_estimation.observable.PoseEstimationObserver
import ai.amani.sdk.modules.selfie.pose_estimation.v2.model.PoseEstimationV2UiState
import ai.amani.sdk.presentation.AmaniMainActivity
import ai.amani.sdk.utils.BitmapUtils
import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * @Author: zekiamani
 * @Date: 6.09.2022
 */
class SelfieCaptureFragment: Fragment() {

    private val args: SelfieCaptureFragmentArgs by navArgs()
    private val viewModel: SelfieCaptureViewModel by viewModels()
    private lateinit var binding: FragmentSelfieCaptureBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_selfie_capture, container, false)
        binding = FragmentSelfieCaptureBinding.bind(view)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        toolBar()

        binding.confirmButton.setOnClickListener{
            viewModel.confirmButtonClick()
        }

        viewModel.initialViewState(args.dataModel.version!!)

        binding.dataModel = args.dataModel

        observeUiState()

        VoiceAssistantSDKManager.play(requireContext(), UiVoiceKey.VOICE_SE0)
    }

    /** Navigates the Manual Selfie Fragment*/
    private fun initManualSelfie() {
        val selfieFragment = Amani.sharedInstance().Selfie().start("XXX_SE_0", object : IFragmentCallBack{
            override fun cb(bitmap: Bitmap?, isDestroyed: Boolean?, file: File?) {
                if (file != null) {
                   val action = SelfieCaptureFragmentDirections.actionSelfieCaptureFragmentToPreviewScreenFragment(
                        PreviewScreenModel(
                            file.absolutePath,
                            args.dataModel,
                            null,
                            viewModel.currentSelfieType()
                        )
                    )

                    findNavController().navigateSafely(action)
                }
            }
        })

        selfieFragment?.let {
            replaceChildFragmentWithoutBackStack(R.id.child_of_selfie, it)
        }?:run {
            showSnackbar("Configuration error, Selfie Capture could not launch")
            popBackStackSafely()
        }
    }

    /** Navigates the Auto Selfie Fragment*/
    private fun initAutoSelfie() {
        Amani.sharedInstance().AutoSelfieCapture().setCustomUI(
            ai.amani.R.color.white,
            20,
            ai.amani.R.color.white,
            true,
            100,
            10,
            args.dataModel.version?.faceIsTooFarText?: "Close enough",
            args.dataModel.version?.faceNotInsideText?: "Face not found",
            args.dataModel.version?.holdStableText?: "Please hold stable",
            args.dataModel.version?.selfieAlertDescription?: "Failed",
            ai.amani.R.color.white,
            ai.amani.R.color.approve_green)

        if (AmaniMainActivity.binding == null) return

        val selfieFragment = Amani.sharedInstance().AutoSelfieCapture().start("XXX_SE_0",
            null, AmaniMainActivity.binding!!.fragmentContainerView,object: IFragmentCallBack{
                override fun cb(
                    bitmap: Bitmap?,
                    manualButtonActivated: Boolean?,
                    file: File?
                ) {
                    if (bitmap != null) {
                        val saved = BitmapUtils.saveBitmapAsFile(bitmap, "selfie-a",requireContext())
                        val action = SelfieCaptureFragmentDirections.actionSelfieCaptureFragmentToPreviewScreenFragment(
                            PreviewScreenModel(
                                saved!!.absolutePath,
                                args.dataModel,
                                null,
                                viewModel.currentSelfieType()
                            )
                        )

                        findNavController().navigateSafely(action)
                    }
                }
            })
        selfieFragment?.let {
            replaceChildFragmentWithoutBackStack(R.id.child_of_selfie, it)
        }?:run {
            showSnackbar("Configuration error, Auto Selfie Capture could not launch")
            findNavController().popBackStack()
        }
    }

    /** Navigates the Selfie Pose Estimation V2 (360° head-rotation) Fragment*/
    @OptIn(ai.amani.base.annotiations.AmaniExperimental::class)
    private fun initSelfiePoseEstimationV2(
        videoRecord: Boolean?
    ) {
        val prep = args.dataModel.version?.poseEstimationV2Preparation

        val builder = Amani.sharedInstance().SelfiePoseEstimation()
            .BuilderV2()
            .userInterfaceColors(
                overlayBackgroundColor = ai.amani.R.color.white,
                appFontColor = ai.amani.R.color.color_black
            )
            .userInterfaceTexts(
                faceStraight = args.dataModel.version?.keepStraightText,
                turnLeft = args.dataModel.version?.turnLeftText,
                turnRight = args.dataModel.version?.turnRightText,
                faceNotInside = args.dataModel.version?.faceNotInsideText,
                faceTooFar = args.dataModel.version?.faceIsTooFarText,
                holdPhoneVertically = args.dataModel.version?.holdStableText,
                alertTitle = args.dataModel.version?.selfieAlertTitle,
                alertDescription = args.dataModel.version?.selfieAlertDescription,
                alertTryAgain = args.dataModel.version?.selfieAlertTryAgain
            )
            .onUiStateChanged { state ->
                when (state) {
                    PoseEstimationV2UiState.PREPARATION_STARTED -> {
                        VoiceAssistantSDKManager.play(requireContext(), UiVoiceKey.VOICE_SE1)
                    }

                    PoseEstimationV2UiState.PREPARATION_CONFIRMED -> {
                        VoiceAssistantSDKManager.stop()
                    }

                    else -> Unit
                }
            }
            .videoRecord(videoRecord = videoRecord)
            .ovalViewAnimationDurationMilSec(500)
            .observe(observable)

        // Core SDK 3.21.5: the preparation video is gone and every piece of pose-V2 artwork
        // is host-supplied. The UI SDK ships it and applies the same wiring the V2 (Compose)
        // selfie screen uses, so both flows show one guide.
        SelfiePoseEstimationV2Setup.apply(
            builder = builder,
            preparation = prep,
            featureConfig = args.dataModel.featureConfig
        )

        val selfieFragment = builder.build(requireContext())
        selfieFragment?.let {
            replaceChildFragmentWithoutBackStack(R.id.child_of_selfie, it)
        } ?: run {
            showSnackbar("Configuration error, Pose Estimation V2 could not launch")
            findNavController().popBackStack()
        }
    }

    /** Navigates the Selfie Pose Estimation Fragment*/
    private fun initSelfiePoseEstimation(
        requestedOrderNumber: Int,
        videoRecord: Boolean?
    ) {
        val selfieFragment = Amani.sharedInstance().SelfiePoseEstimation()
            .Builder()
            .requestedPoseNumber(requestedOrderNumber)
            .ovalViewAnimationDurationMilSec(500)
            .videoRecord(videoRecord = videoRecord)
            .observe(observable)
            .onGuidanceChanged(::playPoseGuidance)
            .userInterfaceColors(
                ai.amani.R.color.white,
                ai.amani.R.color.approve_green,
                ai.amani.R.color.error_red,
                ai.amani.R.color.color_black,
                ai.amani.R.color.color_black,
                ai.amani.R.color.color_black,
                ai.amani.R.color.white,
                ai.amani.R.color.white)
            .userInterfaceTexts(
                faceNotInside = args.dataModel.version?.faceNotInsideText?: "Your face is not inside the area",
                faceNotStraight = args.dataModel.version?.faceNotStraightText?: "Your face is not straight",
                faceIsTooFar = args.dataModel.version?.faceIsTooFarText?: "Your face is too far from camera",
                holdPhoneVertically = args.dataModel.version?.holdStableText?: "Please keep straight the phone",
                alertTitle = args.dataModel.version?.selfieAlertTitle?: "Verification Failed",
                alertDescription = args.dataModel.version?.selfieAlertDescription?: "Failed",
                alertTryAgain = args.dataModel.version?.selfieAlertTryAgain?: "Try Again",
                turnLeft = args.dataModel.version?.turnLeftText?: "Turn left",
                turnRight = args.dataModel.version?.turnRightText?: "Turn right",
                turnUp = args.dataModel.version?.turnUpText?: "Turn up",
                turnDown = args.dataModel.version?.turnDownText?: "Turn down",
                faceStraight = args.dataModel.version?.keepStraightText?: "Look straight",
            )
            .build(requireContext())
        selfieFragment?.let {
            replaceChildFragmentWithoutBackStack(R.id.child_of_selfie, it)
        }?:run {
            showSnackbar("Configuration error, Pose Estimation could not launch")
            findNavController().popBackStack()
        }
    }

    /**
     * Voice prompt for each pose estimation v1 stage. Core delivers each stage once, on the main
     * thread; the previous prompt is stopped so a quick stage change never overlaps two prompts.
     */
    private fun playPoseGuidance(guidance: PoseEstimationGuidance) {
        val context = context ?: return
        val key = when (guidance) {
            PoseEstimationGuidance.STRAIGHT -> UiVoiceKey.VOICE_SE_STRAIGHT
            PoseEstimationGuidance.LEFT -> UiVoiceKey.VOICE_SE_LEFT
            PoseEstimationGuidance.RIGHT -> UiVoiceKey.VOICE_SE_RIGHT
            PoseEstimationGuidance.UP -> UiVoiceKey.VOICE_SE_UP
            PoseEstimationGuidance.DOWN -> UiVoiceKey.VOICE_SE_DOWN
        }
        VoiceAssistantSDKManager.stop()
        VoiceAssistantSDKManager.play(context, key)
    }

    private val observable: PoseEstimationObserver = object : PoseEstimationObserver {
        override fun onSuccess(bitmap: Bitmap?) {
            bitmap?.let {

                val file = BitmapUtils.saveBitmapAsFile(it,"selfie-pe",requireContext())

                val action = SelfieCaptureFragmentDirections.actionSelfieCaptureFragmentToPreviewScreenFragment(
                    PreviewScreenModel(
                        file!!.absolutePath,
                        args.dataModel,
                        null,
                        viewModel.currentSelfieType()
                    )
                )

                findNavController().navigateSafely(action)
            }?: run {
                findNavController().popBackStack()
            }
        }

        override fun onFailure(reason: OnFailurePoseEstimation, currentAttempt: Int) {
        }

        override fun onError(error: Error) {
        }
    }

    private fun observeUiState() {
        CoroutineScope(Dispatchers.Main).launch {
            // repeatOnLifecycle launches the block in a new coroutine every time the
            // lifecycle is in the STARTED state (or above) and cancels it when it's STOPPED.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // Trigger the flow and start listening for values.
                // Note that this happens when lifecycle is STARTED and stops
                // collecting when the lifecycle is STOPPED
                viewModel.uiState.collect{
                    when(it) {

                        is SelfieCaptureUIState.FirstAnimation -> {
                            binding.selfieAnimationFirst.let { animation ->
                                animation.setAnimation(R.raw.animation_first_selfie_instruction)
                                animation.playAnimation()
                            }
                        }

                        is SelfieCaptureUIState.SecondAnimation -> {
                            binding.selfieAnimationFirst.let { animation ->
                                animation.slideLeft{
                                    binding.selfieAnimationSecond.let { animation2 ->
                                        animation2.setAnimation(R.raw.animation_second_selfie_instruction)
                                        animation2.playAnimation()
                                    }
                                }
                            }
                        }

                        is SelfieCaptureUIState.Navigate -> {

                            when(it.navigateTo) {
                                is SelfieType.Manual -> {
                                    if (!isAdded) return@collect
                                    binding.confirmButton.gone()
                                    binding.selfieAnimationFirst.slideLeft()
                                    initManualSelfie()
                                }

                                is SelfieType.Auto -> {
                                    if (!isAdded) return@collect
                                    binding.confirmButton.gone()
                                    binding.selfieAnimationFirst.slideLeft()
                                    initAutoSelfie()
                                }

                                is SelfieType.PoseEstimation -> {
                                    if (!isAdded) return@collect
                                    // Continue pressed on the last instruction animation: the
                                    // intro prompt must not run into the capture, where the
                                    // pose guidance prompts take over.
                                    VoiceAssistantSDKManager.stop()
                                    binding.confirmButton.gone()
                                    binding.selfieAnimationSecond.slideLeft{
                                        val videoRecord = args.dataModel.featureConfig.selfieCaptureVideoRecord?:
                                        args.dataModel.version?.videoRecord?: false

                                        initSelfiePoseEstimation(
                                            requestedOrderNumber = args.dataModel.version!!.selfieType!!,
                                            videoRecord  = videoRecord
                                        )
                                    }
                                }

                                is SelfieType.PoseEstimationV2 -> {
                                    if (!isAdded) return@collect
                                    binding.confirmButton.gone()
                                    binding.selfieAnimationFirst.gone()
                                    binding.selfieAnimationSecond.gone()
                                    binding.textDescription.gone()

                                    val videoRecord = args.dataModel.featureConfig.selfieCaptureVideoRecord?:
                                    args.dataModel.version?.videoRecord?: false

                                    initSelfiePoseEstimationV2(
                                        videoRecord = videoRecord
                                    )
                                }

                                else -> {}
                            }

                            viewModel.setState(SelfieCaptureUIState.Empty)
                        }
                        else -> {
                            //Ignore else state
                        }
                    }
                }
            }
        }
    }

    private fun setToolBarTitle() {
        AmaniMainActivity.setToolBar(
            args.dataModel.version!!.title,
            args.dataModel.generalConfigs!!.appFontColor
        )
    }

    private fun toolBar() {
        setToolBarTitle(
            args.dataModel.version!!.steps[0].captureTitle,
            args.dataModel.generalConfigs!!.appFontColor
        )
    }

    override fun onResume() {
        super.onResume()
        setToolBarTitle()
    }

    override fun onPause() {
        super.onPause()
        VoiceAssistantSDKManager.stop()
    }
}