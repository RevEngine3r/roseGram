package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;

public class LauncherIconController {

    public static void tryFixLauncherIconIfNeeded() {
        for (LauncherIcon icon : LauncherIcon.values()) {
            if (isEnabled(icon)) {
                return;
            }
        }
        setIcon(LauncherIcon.DEFAULT);
    }

    public static boolean isEnabled(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        int i = ctx.getPackageManager().getComponentEnabledSetting(icon.getComponentName(ctx));
        return i == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || i == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon == LauncherIcon.DEFAULT;
    }

    public static void setIcon(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        PackageManager pm = ctx.getPackageManager();
        for (LauncherIcon i : LauncherIcon.values()) {
            pm.setComponentEnabledSetting(i.getComponentName(ctx), i == icon ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED :
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }

    public static LauncherIcon getCurrentIcon() {
        for (LauncherIcon icon : LauncherIcon.values()) {
            if (isEnabled(icon)) {
                return icon;
            }
        }
        return LauncherIcon.DEFAULT;
    }

    public enum LauncherIcon {
        // Default and premium icons from the official Telegram sources.
        DEFAULT("DefaultIcon", R.drawable.icon_background, R.mipmap.icon_foreground, R.string.AppIconDefault, null),
        NOX("NoxIcon", R.drawable.icon_2_background, R.mipmap.icon_foreground, R.string.AppIconNox, "Telegram"),
        NOVA("NovaIcon", R.drawable.icon_3_background, R.mipmap.icon_3_foreground, R.string.AppIconPremium, "Telegram"),
        AQUA("AquaIcon", R.drawable.icon_4_background, R.mipmap.icon_foreground, R.string.AppIconAqua, "Telegram"),
        TURBO("TurboIcon", R.drawable.icon_5_background, R.mipmap.icon_5_foreground, R.string.AppIconTurbo, "Telegram"),
        VINTAGE("VintageIcon", R.drawable.icon_6_background, R.mipmap.icon_6_foreground, R.string.AppIconVintage, "Telegram"),
        // Icons ported from exteraGram (GPLv3, https://github.com/exteraGram/Telegram).
        ETG("EtgIcon", R.color.ic_background, R.mipmap.ic_launcher_etg_foreground, R.string.AppIconEtg, "exteraGram"),
        WINTER("WinterIcon", R.mipmap.ic_launcher_winter_background, R.mipmap.ic_launcher_etg_foreground, R.string.AppIconWinter, "exteraGram"),
        MONET("MonetIcon", R.color.ic_background_monet, R.drawable.ic_foreground_monet, R.string.AppIconMonet, "exteraGram"),
        ORBIT("OrbitIcon", R.color.ic_background, R.mipmap.ic_launcher_orbit_foreground, R.string.AppIconOrbit, "exteraGram"),
        EDITOR("EditorIcon", R.mipmap.ic_launcher_editor_background, R.mipmap.ic_launcher_editor_foreground, R.string.AppIconEditor, "exteraGram"),
        INVINCIBLE("InvincibleIcon", R.mipmap.ic_launcher_invincible_background, R.mipmap.ic_launcher_invincible_foreground, R.string.AppIconInvincible, "exteraGram"),
        ICE_AGE("IceAgeIcon", R.mipmap.ic_launcher_ice_age_background, R.mipmap.ic_launcher_ice_age_foreground, R.string.AppIconIceAge, "exteraGram"),
        CYBERPUNK("CyberpunkIcon", R.color.ic_background_cyberpunk, R.mipmap.ic_launcher_cyberpunk_foreground, R.string.AppIconCyberpunk, "exteraGram"),
        SPACE("SpaceIcon", R.mipmap.ic_launcher_space_background, R.mipmap.ic_launcher_space_foreground, R.string.AppIconSpace, "exteraGram"),
        SUNSET("SunsetIcon", R.mipmap.ic_launcher_sunset_background, R.mipmap.ic_launcher_sunset_foreground, R.string.AppIconSunset, "exteraGram"),
        AMETHYST("AmethystIcon", R.mipmap.ic_launcher_amethyst_background, R.mipmap.ic_launcher_amethyst_foreground, R.string.AppIconAmethyst, "exteraGram"),
        AURORA("AuroraIcon", R.mipmap.ic_launcher_aurora_background, R.mipmap.ic_launcher_aurora_foreground, R.string.AppIconAurora, "exteraGram"),
        ETG_GOOGLE("EtgGoogleIcon", android.R.color.white, R.mipmap.ic_launcher_google_foreground, R.string.AppIconEtgGoogle, "exteraGram"),
        MOLE("MoleIcon", R.mipmap.ic_launcher_mole_background, R.mipmap.ic_launcher_mole_foreground, R.string.AppIconMole, "@whatwherewhywhen"),
        ECHPOCHMAK("EchpochmakIcon", R.mipmap.ic_launcher_echpochmak_background, R.mipmap.ic_launcher_echpochmak_foreground, R.string.AppIconEchpochmak, "@whatwherewhywhen"),
        HAMSTER("HamsterIcon", R.mipmap.ic_launcher_hamster_background, R.mipmap.ic_launcher_hamster_foreground, R.string.AppIconHamster, "@whatwherewhywhen"),
        FISH("FishIcon", R.mipmap.ic_launcher_fish_background, R.mipmap.ic_launcher_fish_foreground, R.string.AppIconFish, "@whatwherewhywhen"),
        JELLYFISH("JellyfishIcon", R.mipmap.ic_launcher_jellyfish_background, R.mipmap.ic_launcher_jellyfish_foreground, R.string.AppIconJellyfish, "@whatwherewhywhen"),
        AVATAR("AvatarIcon", R.mipmap.ic_launcher_avatar_background, R.mipmap.ic_launcher_avatar_foreground, R.string.AppIconAvatar, "@cIick_cIack"),
        FROG("FrogIcon", R.mipmap.ic_launcher_frog_background, R.mipmap.ic_launcher_frog_foreground, R.string.AppIconFrog, "@cIick_cIack"),
        HUMAN("HumanIcon", R.mipmap.ic_launcher_human_background, R.mipmap.ic_launcher_human_foreground, R.string.AppIconHuman, "@cIick_cIack"),
        PSYCHOSIS("PsychosisIcon", R.mipmap.ic_launcher_psychosis_background, R.mipmap.ic_launcher_psychosis_foreground, R.string.AppIconPsychosis, "@cIick_cIack"),
        NASA("NasaIcon", R.mipmap.ic_launcher_nasa_background, R.mipmap.ic_launcher_nasa_foreground, R.string.AppIconNasa, "@cIick_cIack"),
        SPONGE("SpongeIcon", R.mipmap.ic_launcher_sponge_background, R.mipmap.ic_launcher_sponge_foreground, R.string.AppIconSponge, "@nneeuurr"),
        FLAPPY("FlappyIcon", R.mipmap.ic_launcher_flappy_background, R.mipmap.ic_launcher_flappy_foreground, R.string.AppIconFlappy, "@nneeuurr"),
        NYAN_CAT("NyanCatIcon", R.mipmap.ic_launcher_nyan_cat_background, R.mipmap.ic_launcher_nyan_cat_foreground, R.string.AppIconNyanCat, "@n1ksly"),
        XP("XpIcon", R.mipmap.ic_launcher_xp_background, R.mipmap.ic_launcher_xp_foreground, R.string.AppIconXp, "@weizoqq"),
        CANDY("CandyIcon", R.mipmap.ic_launcher_candy_background, R.mipmap.ic_launcher_candy_foreground, R.string.AppIconCandy, "@impulz3"),
        GUITAR("GuitarIcon", R.mipmap.ic_launcher_guitar_background, R.mipmap.ic_launcher_guitar_foreground, R.string.AppIconGuitar, "@nekto_nkt"),
        SUS("SusIcon", R.color.ic_background_sus, R.mipmap.ic_launcher_sus_foreground, R.string.AppIconSus, "@MilesBlooper"),
        OSU("OsuIcon", R.mipmap.ic_launcher_osu_background, R.mipmap.ic_launcher_osu_foreground, R.string.AppIconOsu, "@ataeshi"),
        GOOGLE26("Google26Icon", android.R.color.white, R.mipmap.ic_launcher_google26_foreground, R.string.AppIconGoogle26, "@Slucket");

        public final String key;
        public final int background;
        public final int foreground;
        public final int title;
        public final String author;

        private ComponentName componentName;

        public ComponentName getComponentName(Context ctx) {
            if (componentName == null) {
                componentName = new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
            }
            return componentName;
        }

        LauncherIcon(String key, int background, int foreground, int title, String author) {
            this.key = key;
            this.background = background;
            this.foreground = foreground;
            this.title = title;
            this.author = author;
        }
    }
}
