package fr.xephi.authme.command.executable.captcha;

import fr.xephi.authme.command.PlayerCommand;
import fr.xephi.authme.data.auth.PlayerCache;
import fr.xephi.authme.data.captcha.LoginCaptchaManager;
import fr.xephi.authme.data.captcha.RegistrationCaptchaManager;
import fr.xephi.authme.data.limbo.LimboMessageType;
import fr.xephi.authme.data.limbo.LimboService;
import fr.xephi.authme.datasource.DataSource;
import fr.xephi.authme.message.MessageKey;
import fr.xephi.authme.platform.DialogAdapter;
import fr.xephi.authme.process.register.RegisterSecondaryArgument;
import fr.xephi.authme.process.register.RegistrationType;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.service.DialogStateService;
import fr.xephi.authme.service.DialogWindowService;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import org.bukkit.entity.Player;

import javax.inject.Inject;
import java.util.List;

/**
 * Captcha command, allowing a player to solve a captcha.
 */
public class CaptchaCommand extends PlayerCommand {

    @Inject
    private PlayerCache playerCache;

    @Inject
    private LoginCaptchaManager loginCaptchaManager;

    @Inject
    private RegistrationCaptchaManager registrationCaptchaManager;

    @Inject
    private CommonService commonService;

    @Inject
    private LimboService limboService;

    @Inject
    private DataSource dataSource;

    @Inject
    private DialogAdapter dialogAdapter;

    @Inject
    private DialogWindowService dialogWindowService;

    @Inject
    private DialogStateService dialogStateService;

    @Override
    public void runCommand(Player player, List<String> arguments) {
        final String name = player.getName();

        if (playerCache.isAuthenticated(name)) {
            // No captcha is relevant if the player is logged in
            commonService.send(player, MessageKey.ALREADY_LOGGED_IN_ERROR);
            return;
        }

        if (loginCaptchaManager.isCaptchaRequired(name)) {
            checkLoginCaptcha(player, arguments.get(0));
        } else {
            final boolean isPlayerRegistered = dataSource.isAuthAvailable(name);
            if (!isPlayerRegistered && registrationCaptchaManager.isCaptchaRequired(name)) {
                checkRegisterCaptcha(player, arguments.get(0));
            } else {
                MessageKey errorMessage = isPlayerRegistered ? MessageKey.USAGE_LOGIN : MessageKey.USAGE_REGISTER;
                commonService.send(player, errorMessage);
            }
        }
    }

    private void checkLoginCaptcha(Player player, String captchaCode) {
        final boolean isCorrectCode = loginCaptchaManager.checkCode(player, captchaCode);
        if (isCorrectCode) {
            commonService.send(player, MessageKey.CAPTCHA_SUCCESS);
            commonService.send(player, MessageKey.LOGIN_MESSAGE);
            limboService.unmuteMessageTask(player);
        } else {
            String newCode = loginCaptchaManager.getCaptchaCodeOrGenerateNew(player.getName());
            commonService.send(player, MessageKey.CAPTCHA_WRONG_ERROR, newCode);
        }
    }

    private void checkRegisterCaptcha(Player player, String captchaCode) {
        final boolean isCorrectCode = registrationCaptchaManager.checkCode(player, captchaCode);
        if (isCorrectCode) {
            commonService.send(player, MessageKey.REGISTER_CAPTCHA_SUCCESS);
            commonService.send(player, MessageKey.REGISTER_MESSAGE);
            showRegisterDialogIfEnabled(player);
        } else {
            String newCode = registrationCaptchaManager.getCaptchaCodeOrGenerateNew(player.getName());
            commonService.send(player, MessageKey.CAPTCHA_WRONG_ERROR, newCode);
        }
        limboService.resetMessageTask(player, LimboMessageType.REGISTER);
    }

    private void showRegisterDialogIfEnabled(Player player) {
        if (!commonService.getProperty(RegistrationSettings.USE_DIALOG_UI) || !dialogAdapter.isDialogSupported()) {
            return;
        }

        RegistrationType registrationType = commonService.getProperty(RegistrationSettings.REGISTRATION_TYPE);
        RegisterSecondaryArgument secondArg = commonService.getProperty(RegistrationSettings.REGISTER_SECOND_ARGUMENT);
        dialogAdapter.showRegisterDialog(player, registrationType, secondArg,
            dialogWindowService.createRegisterDialog(player, registrationType, secondArg));
        dialogStateService.markDialogOpen(player);
    }
}
