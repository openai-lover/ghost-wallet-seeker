"""Export the commissioned, equal-cell RGBA atlases to Android resources."""
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
RES = HERE.parent / "android/app/src/main/res/drawable-nodpi"


def export(file, columns, names, size=128):
    master = Image.open(HERE / file).convert("RGBA")
    rows = (len(names) + columns - 1) // columns
    for index, name in enumerate(names):
        row, col = divmod(index, columns)
        x0, x1 = [round(i * master.width / columns) for i in (col, col + 1)]
        y0, y1 = [round(i * master.height / rows) for i in (row, row + 1)]
        tile = master.crop((x0, y0, x1, y1))
        output_size = 448 if name == "ghost_hero" else size
        tile.thumbnail((output_size, output_size), Image.Resampling.LANCZOS)
        tile.save(RES / (name + ".webp"), quality=92, method=6)


if __name__ == "__main__":
    RES.mkdir(parents=True, exist_ok=True)
    export("first-six.png", 3, ["ghost_hero", "ghost_hold", "ghost_rule", "ghost_ai", "act_create", "act_replay"], 192)
    export("match-actions.png", 4, [
        "act_connect","act_practice","act_interpret","act_edit","act_clarify","act_compare","act_sign","act_turning",
        "act_change","act_rematch","act_challenge","act_evidence","act_verify","act_share","act_copy","act_download"])
    export("controls.png", 4, [
        "act_retry","act_stake","act_buy","act_sell","act_hold","nav_home","nav_league","nav_ghosts",
        "util_back","util_close","util_settings","util_more","act_alerts","act_import","act_memo","act_open"])
