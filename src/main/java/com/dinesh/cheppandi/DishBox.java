package com.dinesh.cheppandi;

import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;

/** The HDMI input of the dish box, for the talk screen and for its own remote button. */
final class DishBox {

    private DishBox() {
    }

    static Intent intent(Context context) {
        return new Intent(Intent.ACTION_VIEW,
                TvContract.buildChannelUriForPassthroughInput(context.getString(R.string.dish_input)))
                .setPackage(context.getString(R.string.live_tv_package))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
