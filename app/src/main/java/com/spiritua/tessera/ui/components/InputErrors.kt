package com.spiritua.tessera.ui.components

import com.spiritua.tessera.R
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.security.InputRules.EmailProblem
import com.spiritua.tessera.security.InputRules.HandleProblem
import com.spiritua.tessera.security.InputRules.PasswordProblem

/** Messages traduits et non techniques pour les problèmes de saisie (voir security/InputRules.kt). */
object InputErrors {
    fun email(p: EmailProblem): String = Tr.s(
        when (p) {
            EmailProblem.EMPTY -> R.string.email_err_empty
            EmailProblem.SPACES -> R.string.email_err_spaces
            EmailProblem.INVISIBLE -> R.string.email_err_invisible
            EmailProblem.QUOTED -> R.string.email_err_quoted
            EmailProblem.IP_LITERAL -> R.string.email_err_ip
            EmailProblem.AT_COUNT -> R.string.email_err_at
            EmailProblem.LOCAL_EMPTY -> R.string.email_err_local_empty
            EmailProblem.DOMAIN_EMPTY -> R.string.email_err_domain_empty
            EmailProblem.LOCAL_TOO_LONG -> R.string.email_err_local_long
            EmailProblem.LOCAL_CHARS -> R.string.email_err_local_chars
            EmailProblem.LOCAL_DOT_EDGE -> R.string.email_err_local_dot
            EmailProblem.DOUBLE_DOT -> R.string.email_err_double_dot
            EmailProblem.DOMAIN_DOT_EDGE -> R.string.email_err_domain_dot
            EmailProblem.DOMAIN_CHARS -> R.string.email_err_domain_chars
            EmailProblem.DOMAIN_NO_DOT -> R.string.email_err_no_dot
            EmailProblem.LABEL_TOO_LONG -> R.string.email_err_label_long
            EmailProblem.LABEL_HYPHEN -> R.string.email_err_hyphen
            EmailProblem.TLD_INVALID -> R.string.email_err_tld
            EmailProblem.TOO_LONG -> R.string.email_err_too_long
            EmailProblem.DISPOSABLE -> R.string.email_err_disposable
        },
    )

    fun password(p: PasswordProblem): String = Tr.s(
        when (p) {
            PasswordProblem.TOO_SHORT -> R.string.pw_err_short
            PasswordProblem.TOO_LONG -> R.string.pw_err_long
            PasswordProblem.CONTROL -> R.string.pw_err_control
            PasswordProblem.COMMON -> R.string.pw_err_common
            PasswordProblem.LIKE_HANDLE -> R.string.pw_err_handle
            PasswordProblem.LIKE_EMAIL -> R.string.pw_err_email
            PasswordProblem.WEAK -> R.string.pw_err_weak
        },
    )

    fun handle(p: HandleProblem): String = Tr.s(
        when (p) {
            HandleProblem.EMPTY, HandleProblem.TOO_SHORT -> R.string.handle_err_short
            HandleProblem.INVISIBLE -> R.string.handle_err_invisible
            HandleProblem.LOOKALIKE -> R.string.handle_err_lookalike
            HandleProblem.MIXED_SCRIPTS -> R.string.handle_err_mixed
            HandleProblem.BAD_CHARS -> R.string.handle_err_chars
            HandleProblem.TOO_LONG -> R.string.handle_err_long
            HandleProblem.EDGE_UNDERSCORE -> R.string.handle_err_edge
            HandleProblem.RESERVED -> R.string.handle_err_reserved
        },
    )
}
