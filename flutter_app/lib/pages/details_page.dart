import 'package:flutter/material.dart';
import 'package:get/get.dart';

import '../controllers/details_controller.dart';
import '../models/movie.dart';
import '../widgets/poster_image.dart';

class DetailsPage extends StatelessWidget {
  final String imdbId;
  const DetailsPage({super.key, required this.imdbId});

  @override
  Widget build(BuildContext context) {
    // GetX disposes this controller automatically when the page is popped.
    final c = Get.put(DetailsController(imdbId), tag: imdbId);

    return Scaffold(
      body: SafeArea(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Padding(
              padding: const EdgeInsets.only(left: 8, top: 8),
              child: TextButton.icon(
                onPressed: () => Get.back(),
                icon: const Icon(Icons.arrow_back),
                label: const Text('Back'),
              ),
            ),
            Expanded(
              child: Obx(() {
                if (c.isLoading.value) {
                  return const Center(child: CircularProgressIndicator());
                }
                final error = c.errorMessage.value;
                if (error != null || c.movie.value == null) {
                  return _ErrorView(
                    message: error ?? 'Movie not found',
                    onRetry: c.load,
                  );
                }
                return _MovieContent(movie: c.movie.value!);
              }),
            ),
          ],
        ),
      ),
    );
  }
}

class _ErrorView extends StatelessWidget {
  final String message;
  final VoidCallback onRetry;
  const _ErrorView({required this.message, required this.onRetry});

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Text(
              message,
              textAlign: TextAlign.center,
              style: TextStyle(
                fontSize: 15,
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            ),
          ),
          const SizedBox(height: 12),
          FilledButton.tonal(onPressed: onRetry, child: const Text('Retry')),
        ],
      ),
    );
  }
}

class _MovieContent extends StatelessWidget {
  final MovieDetails movie;
  const _MovieContent({required this.movie});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;

    final meta = [
      movie.year,
      if (movie.type != null)
        '${movie.type![0].toUpperCase()}${movie.type!.substring(1)}',
      movie.rated,
      movie.runtime,
    ].whereType<String>().join('  •  ');

    String? ratingText;
    if (movie.imdbRating != null) {
      ratingText = movie.imdbVotes != null
          ? 'IMDb ${movie.imdbRating} / 10 (${movie.imdbVotes} votes)'
          : 'IMDb ${movie.imdbRating} / 10';
    }

    final rows = <MapEntry<String, String>>[
      if (movie.released != null) MapEntry('Released', movie.released!),
      if (movie.language != null) MapEntry('Language', movie.language!),
      if (movie.country != null) MapEntry('Country', movie.country!),
      if (movie.awards != null) MapEntry('Awards', movie.awards!),
      if (movie.totalSeasons != null) MapEntry('Seasons', movie.totalSeasons!),
      if (movie.metascore != null) MapEntry('Metascore', movie.metascore!),
      ...movie.ratings,
    ];

    Widget sectionTitle(String text) => Padding(
          padding: const EdgeInsets.only(top: 20),
          child: Text(
            text,
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.bold,
              color: scheme.onSurface,
            ),
          ),
        );

    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Center(
            child: PosterImage(
                url: movie.poster, width: 200, height: 300, radius: 16),
          ),
          const SizedBox(height: 16),
          SizedBox(
            width: double.infinity,
            child: Text(
              movie.title ?? 'Unknown title',
              textAlign: TextAlign.center,
              style: TextStyle(
                fontSize: 24,
                fontWeight: FontWeight.bold,
                color: scheme.onSurface,
              ),
            ),
          ),
          if (meta.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: SizedBox(
                width: double.infinity,
                child: Text(
                  meta,
                  textAlign: TextAlign.center,
                  style: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
                ),
              ),
            ),
          if (ratingText != null)
            Padding(
              padding: const EdgeInsets.only(top: 8),
              child: SizedBox(
                width: double.infinity,
                child: Text(
                  ratingText,
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.bold,
                    color: scheme.primary,
                  ),
                ),
              ),
            ),
          if (movie.genre != null)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: SizedBox(
                width: double.infinity,
                child: Text(
                  movie.genre!,
                  textAlign: TextAlign.center,
                  style: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
                ),
              ),
            ),
          if (movie.plot != null) ...[
            sectionTitle('Plot'),
            const SizedBox(height: 4),
            Text(
              movie.plot!,
              style: TextStyle(
                fontSize: 15,
                height: 1.3,
                color: scheme.onSurface,
              ),
            ),
          ],
          if (movie.director != null ||
              movie.writer != null ||
              movie.actors != null) ...[
            sectionTitle('Cast & Crew'),
            const SizedBox(height: 4),
            if (movie.director != null)
              _CrewLine(label: 'Director', value: movie.director!),
            if (movie.writer != null)
              _CrewLine(label: 'Writer', value: movie.writer!),
            if (movie.actors != null)
              _CrewLine(label: 'Cast', value: movie.actors!),
          ],
          if (rows.isNotEmpty) ...[
            sectionTitle('Details'),
            const SizedBox(height: 4),
            for (final row in rows) _DetailRow(label: row.key, value: row.value),
          ],
        ],
      ),
    );
  }
}

class _DetailRow extends StatelessWidget {
  final String label;
  final String value;
  const _DetailRow({required this.label, required this.value});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            flex: 1,
            child: Text(
              label,
              style: TextStyle(
                fontSize: 14,
                fontWeight: FontWeight.bold,
                color: scheme.onSurfaceVariant,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            flex: 2,
            child: Text(
              value,
              style: TextStyle(fontSize: 15, color: scheme.onSurface),
            ),
          ),
        ],
      ),
    );
  }
}

class _CrewLine extends StatelessWidget {
  final String label;
  final String value;
  const _CrewLine({required this.label, required this.value});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Text.rich(
        TextSpan(
          children: [
            TextSpan(
              text: '$label: ',
              style: TextStyle(
                fontWeight: FontWeight.bold,
                color: scheme.onSurfaceVariant,
              ),
            ),
            TextSpan(text: value),
          ],
        ),
        style: TextStyle(fontSize: 14, height: 1.4, color: scheme.onSurface),
      ),
    );
  }
}
