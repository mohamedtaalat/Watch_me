import 'package:flutter/material.dart';
import 'package:get/get.dart';

import '../controllers/search_controller.dart';
import '../models/movie.dart';
import '../widgets/poster_image.dart';
import 'details_page.dart';

class HomePage extends StatelessWidget {
  const HomePage({super.key});

  @override
  Widget build(BuildContext context) {
    final c = Get.put(MovieSearchController());
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;

    return Scaffold(
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Find a movie',
                style: theme.textTheme.headlineSmall?.copyWith(
                  fontSize: 26,
                  fontWeight: FontWeight.bold,
                  color: scheme.onSurface,
                ),
              ),
              const SizedBox(height: 16),

              // Search field + button
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(
                    child: Obx(
                      () => TextField(
                        controller: c.textController,
                        textInputAction: TextInputAction.search,
                        onSubmitted: (_) => c.search(),
                        maxLines: 1,
                        decoration: InputDecoration(
                          labelText: 'Movie name',
                          errorText: c.inputError.value,
                          prefixIcon: const Icon(Icons.search),
                          border: OutlineInputBorder(
                            borderRadius: BorderRadius.circular(16),
                          ),
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  SizedBox(
                    height: 56,
                    child: Obx(
                      () => FilledButton(
                        onPressed: c.status.value == SearchStatus.loading
                            ? null
                            : c.search,
                        style: FilledButton.styleFrom(
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(16),
                          ),
                        ),
                        child: const Text(
                          'Search',
                          style: TextStyle(fontWeight: FontWeight.bold),
                        ),
                      ),
                    ),
                  ),
                ],
              ),

              const SizedBox(height: 20),
              Text(
                'Results',
                style: theme.textTheme.titleMedium?.copyWith(
                  fontSize: 18,
                  fontWeight: FontWeight.bold,
                  color: scheme.onSurface,
                ),
              ),
              const SizedBox(height: 8),

              Expanded(child: Obx(() => _buildResults(context, c))),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildResults(BuildContext context, MovieSearchController c) {
    switch (c.status.value) {
      case SearchStatus.loading:
        return const Center(child: CircularProgressIndicator());

      case SearchStatus.success:
        return ListView.builder(
          padding: const EdgeInsets.only(bottom: 16),
          itemCount: c.movies.length,
          itemBuilder: (context, i) => _MovieResultCard(
            movie: c.movies[i],
            onTap: () => Get.to(() => DetailsPage(imdbId: c.movies[i].imdbId)),
          ),
        );

      case SearchStatus.idle:
        return _CenteredMessage('Search for a movie to see the results here');

      case SearchStatus.empty:
      case SearchStatus.error:
        return _CenteredMessage(c.message.value);
    }
  }
}

class _CenteredMessage extends StatelessWidget {
  final String text;
  const _CenteredMessage(this.text);

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Text(
          text,
          textAlign: TextAlign.center,
          style: TextStyle(
            fontSize: 15,
            color: Theme.of(context).colorScheme.onSurfaceVariant,
          ),
        ),
      ),
    );
  }
}

class _MovieResultCard extends StatelessWidget {
  final MovieSummary movie;
  final VoidCallback onTap;

  const _MovieResultCard({required this.movie, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;

    final meta = [
      if (movie.year != null) movie.year!,
      if (movie.type != null)
        '${movie.type![0].toUpperCase()}${movie.type!.substring(1)}',
    ].join('  •  ');

    return Card(
      elevation: 0,
      margin: const EdgeInsets.symmetric(vertical: 4),
      clipBehavior: Clip.antiAlias,
      color: scheme.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: scheme.outlineVariant),
      ),
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Row(
            children: [
              PosterImage(url: movie.poster, width: 56, height: 80, radius: 10),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      movie.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.bold,
                        color: scheme.onSurface,
                      ),
                    ),
                    if (meta.isNotEmpty) ...[
                      const SizedBox(height: 4),
                      Text(
                        meta,
                        style: TextStyle(
                          fontSize: 14,
                          color: scheme.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
