package app.lumiere.core.auth

/**
 * What the projector beam on the stage is doing. [light] is how bright it is
 * (0 off, 1 full), [aim] how far it turns towards the form, as a share of the
 * stage's width.
 */
enum class BeamMood(
    val light: Float,
    val aim: Float,
) {
    /** Full beam, resting on the poster wall. */
    Idle(1f, 0f),

    /** Down low while a hidden password is typed: nobody is looking. */
    Dimmed(0.12f, 0f),

    /** Half up, turned towards the form, while the password is shown. */
    HalfUp(0.55f, 0.3f),

    /** Sweeping across the wall while the sign-in is checked. */
    Sweeping(1f, 0f),

    /** Flashing red and shaking at a refused sign-in. */
    Refused(1f, 0f),
    ;

    /** Swings fast from side to side. */
    val sweeps: Boolean get() = this == Sweeping

    /** Flashes the error colour and shakes. */
    val flashes: Boolean get() = this == Refused
}

/**
 * The beam's mood for the form as it stands. Signing in outranks a refusal
 * still on screen, and a refusal outranks the password field.
 */
fun beamMood(
    busy: Boolean,
    refused: Boolean,
    passwordFocused: Boolean,
    passwordShown: Boolean,
): BeamMood =
    when {
        busy -> BeamMood.Sweeping
        refused -> BeamMood.Refused
        passwordFocused && passwordShown -> BeamMood.HalfUp
        passwordFocused -> BeamMood.Dimmed
        else -> BeamMood.Idle
    }
