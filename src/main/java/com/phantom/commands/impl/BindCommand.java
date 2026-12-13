package com.phantom.commands.impl;

import com.phantom.Phantom;
import com.phantom.commands.Command;
import com.phantom.modules.Module;
import com.phantom.utils.KeyboardUtils;

import java.util.ArrayList;
import java.util.List;

/** .bind <module> <key|none>  /  .bind list  /  .bind clear */
public class BindCommand extends Command {

    public BindCommand() {
        super("bind", "Binds a key to a module (toggles it).", "bind <module> <key|none> | list | clear", "binds", "b");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        String first = args[0].toLowerCase();
        if (first.equals("list")) {
            list();
            return;
        }
        if (first.equals("clear")) {
            for (Module module : Phantom.MODULE_MANAGER.getModules()) {
                if (module.isBindable() && module.getBind() != 0) module.setBindSilently(0);
            }
            Phantom.MODULE_MANAGER.saveBinds();
            success("All binds cleared.");
            return;
        }

        Module module = findModule(args[0]);
        if (module == null) {
            error("No module called \"" + args[0] + "\".");
            return;
        }
        if (!module.isBindable()) {
            error(module.getName() + " is always on and has no toggle key.");
            return;
        }

        if (args.length < 2) {
            info(module.getName() + " is bound to " + KeyboardUtils.getKeyName(module.getBind()) + ".");
            return;
        }

        int key = KeyboardUtils.parseKey(args[1]);
        if (key == Integer.MIN_VALUE) {
            error("Unknown key \"" + args[1] + "\". Use a letter, a digit, F1-F12, RSHIFT, SPACE, MOUSE3... or none.");
            return;
        }

        module.setBind(key);
        if (key == 0) success(module.getName() + " is no longer bound.");
        else success(module.getName() + " is now bound to " + KeyboardUtils.getKeyName(key) + ".");
    }

    private void list() {
        List<String> lines = new ArrayList<>();
        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            if (module.isBindable() && module.getBind() != 0) {
                lines.add(module.getName() + " = " + KeyboardUtils.getKeyName(module.getBind()));
            }
        }
        if (lines.isEmpty()) info("No module is bound. Use .bind <module> <key>");
        else info("Binds: " + String.join(", ", lines));
    }

    private Module findModule(String name) {
        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            if (module.getName().equalsIgnoreCase(name)) return module;
        }
        return null;
    }
}
