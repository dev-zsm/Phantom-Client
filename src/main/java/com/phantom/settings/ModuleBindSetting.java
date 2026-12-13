package com.phantom.settings;

import com.phantom.modules.Module;

/**
 * The "Bind" row every module shows in its settings. It has no value of its own: it reads and writes the
 * bind of its module, so the GUI row, the middle click and the .bind command always agree.
 */
public class ModuleBindSetting extends BindSetting {
    private final Module module;

    public ModuleBindSetting(Module module) {
        super("Bind", "Key that toggles " + module.getName() + ".", 0);
        this.module = module;
    }

    @Override
    public Integer getValue() {
        return module.getBind();
    }

    @Override
    public void setValue(Integer value) {
        module.setBind(value == null ? 0 : value);
    }
}
