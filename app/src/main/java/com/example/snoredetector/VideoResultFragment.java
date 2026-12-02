package com.example.snoredetector;

import android.app.Dialog;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

public final class VideoResultFragment extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        String id = requireArguments().getString("id");
        return VideoResultArchive.dialog(requireContext(),MediaJobs.find(requireContext(),id),
                () -> VideoPlaybackFragment.openPlayer(getChildFragmentManager(),id));
    }
}
