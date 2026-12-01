package cn.nukkit;

import cn.nukkit.entity.Attribute;
import cn.nukkit.entity.effect.EffectType;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.entity.EntityRegainHealthEvent;
import cn.nukkit.event.player.PlayerFoodLevelChangeEvent;
import cn.nukkit.item.ItemFood;

/**
 * @author MEFRREEX
 */
public class PlayerFood {

    private final Player player;

    private int food;
    private final int maxFood;
    private float saturation;
    private double exhaustion;

    private int foodTickTimer;
    private int regenTimer;

    private boolean enabled = true;

    public PlayerFood(Player player, int food, float saturation) {
        this.player = player;
        this.food = food;
        this.maxFood = 20;
        this.saturation = saturation;
    }

    public Player getPlayer() {
        return player;
    }

    public int getFood() {
        return food;
    }

    public void setFood(int food, float saturation) {
        food = Math.max(0, Math.min(food, 20));

        if (food <= 6 && this.food > 6 && this.player.isSprinting()) {
            this.player.setSprinting(false);
        }

        PlayerFoodLevelChangeEvent event = new PlayerFoodLevelChangeEvent(this.player, food, saturation);
        if (!event.call()) {
            this.sendFood(this.food);
            return;
        }

        this.food = event.getFoodLevel();
        this.saturation = Math.min(event.getFoodSaturationLevel(), food);

        this.sendFood();
    }

    public int getMaxFood() {
        return maxFood;
    }

    public float getSaturation() {
        return saturation;
    }

    public void setSaturation(float saturation) {
        saturation = Math.max(0, Math.min(saturation, food));

        PlayerFoodLevelChangeEvent event = new PlayerFoodLevelChangeEvent(player, food, saturation);
        if (event.call()) {
            this.saturation = event.getFoodSaturationLevel();
        }
    }

    public void addFood(ItemFood food) {
        this.addFood(food.getFoodRestore(), food.getSaturationRestore());
    }

    public void setFood(int food) {
        this.setFood(food, -1);
    }

    public void addFood(int food, float saturation) {
        this.setFood(this.food + food, this.saturation + saturation);
    }

    public void sendFood() {
        this.sendFood(this.food);
    }

    public void sendFood(int food) {
        if (this.player.spawned) {
            this.player.setAttribute(Attribute.getAttribute(Attribute.MAX_HUNGER).setValue(food).setDefaultValue(this.getMaxFood()));
        }
    }

    public boolean isHungry() {
        return food < maxFood;
    }

    public double getExhaustion() {
        return exhaustion;
    }

    public void setExhaustion(float exhaustion) {
        while (exhaustion >= 4.0f) {
            exhaustion -= 4.0f;
            float saturation = this.saturation;
            if (saturation > 0) {
                saturation = Math.max(0, saturation - 1.0f);
                this.setSaturation(saturation);
            } else {
                int food = this.food;
                if (food > 0) {
                    food--;
                    this.setFood(Math.max(food, 0));
                }
            }
        }
        this.exhaustion = exhaustion;
    }

    public void exhaust(double amount) {
        if (!this.isEnabled() || Server.getInstance().getDifficulty() == Difficulty.PEACEFUL || player.hasEffect(EffectType.SATURATION)) {
            return;
        }

        double exhaustion = this.exhaustion + amount;

        while (exhaustion >= 4.0f) {
            exhaustion -= 4.0f;

            float saturation = this.saturation;
            if (saturation > 0) {
                saturation = Math.max(0, saturation - 1.0f);
                this.setSaturation(saturation);
            } else {
                int food = this.food;
                if (food > 0) {
                    food--;
                    this.setFood(Math.max(food, 0));
                }
            }
        }

        this.exhaustion = exhaustion;
    }

    public int getFoodTickTimer() {
        return foodTickTimer;
    }

    public void reset() {
        this.food = 20;
        this.saturation = 20;
        this.exhaustion = 0;
        this.foodTickTimer = 0;
        this.sendFood();
    }

    /** Ticks between two heals for the given Java interval and the configured speed. */
    static int interval(int javaTicks, double speed) {
        return (int) Math.max(1, Math.round(javaTicks / Math.max(0.1, Math.min(speed, 20))));
    }

    public void tick(int tickDiff) {
        if (!player.isAlive() || !this.isEnabled()) {
            return;
        }

        double health = player.getHealth();

        this.foodTickTimer += tickDiff;
        if (this.foodTickTimer >= 80) {
            this.foodTickTimer = 0;
        }

        Difficulty difficulty = Server.getInstance().getDifficulty();
        // Ruppim: the regeneration speed is configured in settings.yml (world.natural-regeneration.speed)
        double speed = Server.getInstance().getSettings().world().naturalRegeneration().speed();
        int fastInterval = interval(10, speed);
        int slowInterval = interval(80, speed);

        if (difficulty == Difficulty.PEACEFUL && this.foodTickTimer % 10 == 0) {
            if (this.isHungry()) {
                this.addFood(1, 0);
            }
            if (this.foodTickTimer % 20 == 0 && health < this.player.getMaxHealth()) {
                this.player.heal(new EntityRegainHealthEvent(this.player, 1, EntityRegainHealthEvent.CAUSE_EATING));
            }
        }

        if (difficulty != Difficulty.PEACEFUL) {
            // Java-style natural regeneration
            if (this.saturation > 0 && this.food >= 20) {
                if (health < player.getMaxHealth()) {
                    this.regenTimer += tickDiff;
                    if (this.regenTimer >= fastInterval) {
                        this.regenTimer = 0;
                        float amount = Math.min(this.saturation, 6f);
                        this.player.heal(new EntityRegainHealthEvent(this.player, amount / 6f, EntityRegainHealthEvent.CAUSE_EATING));
                        this.exhaust(amount);
                    }
                } else {
                    this.regenTimer = 0;
                }
            } else if (this.food >= 18) {
                this.regenTimer += tickDiff;
                if (this.regenTimer >= slowInterval) {
                    this.regenTimer = 0;
                    if (health < player.getMaxHealth()) {
                        this.player.heal(new EntityRegainHealthEvent(this.player, 1, EntityRegainHealthEvent.CAUSE_EATING));
                        this.exhaust(6);
                    }
                }
            } else if (this.food <= 0) {
                this.regenTimer += tickDiff;
                if (this.regenTimer >= 80) {
                    this.regenTimer = 0;
                    if ((difficulty == Difficulty.NORMAL && health > 1) || difficulty == Difficulty.HARD) {
                        this.player.attack(new EntityDamageEvent(this.player, EntityDamageEvent.DamageCause.HUNGER, 1));
                    }
                }
            } else {
                this.regenTimer = 0;
            }
        }

        if (difficulty == Difficulty.PEACEFUL && this.foodTickTimer == 0) {
            if (this.food >= 18) {
                if (health < player.getMaxHealth()) {
                    this.player.heal(new EntityRegainHealthEvent(this.player, 1, EntityRegainHealthEvent.CAUSE_EATING));
                    this.exhaust(6);
                }
            } else if (food <= 0) {
                if ((difficulty == Difficulty.PEACEFUL && health > 10) || (difficulty == Difficulty.NORMAL && health > 1) || difficulty == Difficulty.HARD) {
                    this.player.attack(new EntityDamageEvent(this.player, EntityDamageEvent.DamageCause.HUNGER, 1));
                }
            }
        }

        if (this.food <= 6) {
            this.player.setSprinting(false);
        }
    }

    public boolean isEnabled() {
        return !(player.isCreative() || player.isSpectator()) && this.enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}