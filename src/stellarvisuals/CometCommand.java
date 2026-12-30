package stellarvisuals;

import lunalib.lunaUtil.campaign.LunaCampaignRenderer;
import org.lazywizard.console.BaseCommand;
import org.lazywizard.console.CommonStrings;
import org.lazywizard.console.Console;

/**
 * svfx_comet for the mod Console Commands, see data/console/commands.csv. Nothing of ours may use this class: players don't need that mod, and
 * without it the class can't be loaded.
 */
public class CometCommand implements BaseCommand {

    @Override
    public CommandResult runCommand(String args, CommandContext context) {
        if (!context.isInCampaign()) {
            Console.showMessage(CommonStrings.ERROR_CAMPAIGN_ONLY);
            return CommandResult.WRONG_CONTEXT;
        }
        boolean off = args.trim().equalsIgnoreCase("off");
        if (!off && !args.isBlank()) {
            return CommandResult.BAD_SYNTAX;
        }
        if (!(LunaCampaignRenderer.getRendererOfClass(CometRenderer.class) instanceof CometRenderer comets)) {
            Console.showMessage("Stellar Visuals draws no comets in this game, see starsector.log.");
            return CommandResult.ERROR;
        }
        CometRenderer.Answer answer = off ? comets.dismiss() : comets.summon();
        Console.showMessage(answer.text());
        return answer.done() ? CommandResult.SUCCESS : CommandResult.ERROR;
    }
}
