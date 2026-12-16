import 'package:flutter/material.dart';

/// Rounded movie poster with loading + fallback states.
class PosterImage extends StatelessWidget {
  final String? url;
  final double width;
  final double height;
  final double radius;

  const PosterImage({
    super.key,
    required this.url,
    required this.width,
    required this.height,
    required this.radius,
  });

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;

    final placeholder = Container(
      color: scheme.surfaceContainerHighest,
      alignment: Alignment.center,
      child: Icon(Icons.broken_image_outlined,
          color: scheme.onSurfaceVariant, size: width * 0.4),
    );

    return ClipRRect(
      borderRadius: BorderRadius.circular(radius),
      child: SizedBox(
        width: width,
        height: height,
        child: (url == null || url!.isEmpty)
            ? placeholder
            : Image.network(
                url!,
                fit: BoxFit.cover,
                loadingBuilder: (context, child, progress) =>
                    progress == null ? child : placeholder,
                errorBuilder: (context, error, stack) => placeholder,
              ),
      ),
    );
  }
}
