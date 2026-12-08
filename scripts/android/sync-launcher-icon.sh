#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
res_dir="$repo_root/app/src/main/res"

src_icon="${1:-$repo_root/../opl-link/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png}"
if [[ ! -f "$src_icon" ]]; then
  echo "Source iOS icon not found: $src_icon" >&2
  exit 1
fi
command -v magick >/dev/null 2>&1 || { echo "ImageMagick (magick) is required" >&2; exit 1; }

tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

master_bg="$tmp_dir/master-bg.png"
fg_scaled="$tmp_dir/fg-scaled.png"
fg_mask="$tmp_dir/fg-mask.png"
master_fg="$tmp_dir/master-fg.png"
round_base="$tmp_dir/round-base.png"

# Diagonal gradient matching AppIcon.png corners (#FBFEFF -> #E7F0FB -> #D5E5F8)
magick -size 1080x1080 \
  -define gradient:vector="0,0 1080,1080" \
  gradient:"#FBFEFF-#D5E5F8" \
  -colorspace sRGB "$master_bg"

# Resize 1024 iOS icon to 740x740 so the 3D ring (~577px) fits cleanly inside the 660px adaptive circle safe zone
magick "$src_icon" -colorspace sRGB -filter Lanczos -resize 740x740 -alpha set "$fg_scaled"

# Soft 36px inward edge feather inside the outer 11% margin so the gradient blends seamlessly
magick -size 740x740 xc:white \
  -fill black -draw "rectangle 0,0 739,739" \
  -fill white -draw "rectangle 36,36 703,703" \
  -blur 0x16 -colorspace Gray "$fg_mask"

magick "$master_bg" \
  \( "$fg_scaled" "$fg_mask" -alpha off -compose CopyOpacity -composite \) \
  -gravity center -compose Over -composite \
  -colorspace sRGB PNG32:"$master_fg"

# Generate adaptive foreground mipmaps (108dp canvas)
density_fg=(
  "mipmap-mdpi:108"
  "mipmap-hdpi:162"
  "mipmap-xhdpi:216"
  "mipmap-xxhdpi:324"
  "mipmap-xxxhdpi:432"
)
for entry in "${density_fg[@]}"; do
  bucket="${entry%%:*}"
  size="${entry##*:}"
  mkdir -p "$res_dir/$bucket"
  magick "$master_fg" -filter Lanczos -resize "${size}x${size}" PNG32:"$res_dir/$bucket/ic_launcher_foreground.png"
done

# Pre-crop 720x720 center from adaptive master for legacy round icons
magick "$master_fg" -gravity center -crop 720x720+0+0 +repage "$round_base"

# Generate legacy ic_launcher.png (full-bleed squircle/rounded square) & ic_launcher_round.png
density_legacy=(
  "mipmap-mdpi:48"
  "mipmap-hdpi:72"
  "mipmap-xhdpi:96"
  "mipmap-xxhdpi:144"
  "mipmap-xxxhdpi:192"
)
for entry in "${density_legacy[@]}"; do
  bucket="${entry%%:*}"
  size="${entry##*:}"
  mkdir -p "$res_dir/$bucket"

  # Full-bleed rounded square matching iOS icon proportions (~22.5% corner radius)
  r_rect="$(awk -v s="$size" 'BEGIN { printf "%.2f", s * 0.225 }')"
  max_xy="$(awk -v s="$size" 'BEGIN { printf "%.2f", s - 0.5 }')"
  rect_mask="$tmp_dir/mask-rect-$size.png"
  magick -size "${size}x${size}" xc:none \
    -fill white -draw "roundrectangle 0.5,0.5 $max_xy,$max_xy $r_rect,$r_rect" \
    -alpha extract "$rect_mask"
  magick "$src_icon" -colorspace sRGB -filter Lanczos -resize "${size}x${size}" -alpha set \
    "$rect_mask" -compose CopyOpacity -composite \
    PNG32:"$res_dir/$bucket/ic_launcher.png"

  # Legacy round icon
  half="$(awk -v s="$size" 'BEGIN { printf "%.2f", s / 2.0 }')"
  edge="$(awk -v s="$size" 'BEGIN { printf "%.2f", s - 0.5 }')"
  round_mask="$tmp_dir/mask-round-$size.png"
  magick -size "${size}x${size}" xc:none \
    -fill white -draw "circle $half,$half $half,0.5" \
    -alpha extract "$round_mask"
  magick "$round_base" -colorspace sRGB -filter Lanczos -resize "${size}x${size}" -alpha set \
    "$round_mask" -compose CopyOpacity -composite \
    PNG32:"$res_dir/$bucket/ic_launcher_round.png"
done

echo "Synced Android launcher icons from $src_icon"
