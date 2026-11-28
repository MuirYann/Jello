package com.mentalfrostbyte.jello.command.impl;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.command.Command;
import com.mentalfrostbyte.jello.gui.combined.impl.SwitchScreen;
import com.mentalfrostbyte.jello.managers.util.command.ChatCommandArguments;
import com.mentalfrostbyte.jello.managers.util.command.ChatCommandExecutor;
import com.mentalfrostbyte.jello.managers.util.command.CommandException;
import net.minecraft.client.Minecraft;

   
                                                                                           
                                                    
   
public class BackSwitchMenu extends Command {
    public BackSwitchMenu() {
        super("backswitchmenu", "Open the client switch menu");
    }

    @Override
    public void run(String var1, ChatCommandArguments[] args, ChatCommandExecutor executor) throws CommandException {
        if (args.length > 0) {
            throw new CommandException("Too many arguments");
        }

        Minecraft minecraft = Minecraft.getInstance();
                                                                                         
        if (minecraft.currentScreen != null) {
            minecraft.displayGuiScreen(null);
        }

        Client.getInstance().guiManager.handleScreen(new SwitchScreen());
        executor.send("Opening client switch menu.");
    }
}
